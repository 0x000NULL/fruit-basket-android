//! Disc images for CORE-ABI v1.3 (`fb_<x>_create_disc` / `set_disc`): the files of one disc,
//! served to the core through `FbFile` read callbacks.
//!
//! Each file is an open `File` (on Android, a descriptor the app opened and detached with
//! `ParcelFileDescriptor.detachFd`). `FbFile.ctx` points at it and `FbFile.read` is
//! [`read_at`], a positioned read with no seek state, so the core can read any range in any
//! order and never calls back into Kotlin. A [`DiscSet`] owns its files: dropping it closes them.
//! When that may happen is CORE-ABI v1.3 §4's lifetime rule, which the app follows (see
//! `FigCore.kt`): after `destroy`, after a `set_disc` that replaced the disc returns `FB_OK`, or
//! at once when the call that was given the set fails.

use std::ffi::{CString, c_void};
use std::fs::File;
use std::panic::{AssertUnwindSafe, catch_unwind};

/// One file of a disc. Boxed, so `ctx` stays put while the set lives.
pub struct DiscFile {
    name: CString,
    size: u64,
    file: File,
}

impl DiscFile {
    /// A file under its own name (as the cue's FILE line names it). Its size comes from the
    /// file itself.
    pub fn new(name: &str, file: File) -> std::io::Result<DiscFile> {
        let size = file.metadata()?.len();
        // An interior NUL can't be in a file name a cue refers to; cut there.
        let name = CString::new(name.split('\0').next().unwrap_or("")).unwrap_or_default();
        Ok(DiscFile { name, size, file })
    }

    fn read_into(&self, offset: u64, out: &mut [u8]) -> i64 {
        let mut done = 0usize;
        while done < out.len() {
            match read_at(&self.file, &mut out[done..], offset + done as u64) {
                Ok(0) => break, // the end of the file: a short read
                Ok(n) => done += n,
                Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
                Err(_) => return -1,
            }
        }
        done as i64
    }
}

#[cfg(unix)]
fn read_at(f: &File, buf: &mut [u8], offset: u64) -> std::io::Result<usize> {
    std::os::unix::fs::FileExt::read_at(f, buf, offset)
}

// Host tests on Windows. seek_read moves the file position, which nothing else uses.
#[cfg(windows)]
fn read_at(f: &File, buf: &mut [u8], offset: u64) -> std::io::Result<usize> {
    std::os::windows::fs::FileExt::seek_read(f, buf, offset)
}

/// The files of one disc (a cue and its tracks, or a lone .iso / .bin), owned until dropped.
pub struct DiscSet {
    files: Vec<Box<DiscFile>>,
}

impl DiscSet {
    pub fn new(files: Vec<DiscFile>) -> DiscSet {
        DiscSet { files: files.into_iter().map(Box::new).collect() }
    }

    /// Opens files by path, each under its file name (host tests and tools).
    pub fn open_paths(paths: &[std::path::PathBuf]) -> std::io::Result<DiscSet> {
        let mut files = Vec::with_capacity(paths.len());
        for p in paths {
            let name = p.file_name().and_then(|n| n.to_str()).unwrap_or("");
            files.push(DiscFile::new(name, File::open(p)?)?);
        }
        Ok(DiscSet::new(files))
    }

    pub fn len(&self) -> usize {
        self.files.len()
    }

    pub fn is_empty(&self) -> bool {
        self.files.is_empty()
    }

    /// Each file as (name, size, ctx) for a crate's `FbFile`, with [`read_trampoline`] as
    /// `read`. The names and ctxs stay valid while the set lives.
    pub fn entries(&self) -> impl Iterator<Item = (*const std::ffi::c_char, u64, *mut c_void)> + '_ {
        self.files
            .iter()
            .map(|f| (f.name.as_ptr(), f.size, (&**f as *const DiscFile).cast_mut().cast::<c_void>()))
    }
}

/// `FbFile.read`: `len` bytes at `offset` of the file behind `ctx`. Returns the bytes read
/// (fewer only at the end of the file) or -1 on an I/O error, which the core treats as a disc
/// read error. Never unwinds into the core.
///
/// # Safety
/// `ctx` is a [`DiscFile`] from a live [`DiscSet`]; `buf` holds `len` writable bytes.
pub unsafe extern "C" fn read_trampoline(ctx: *mut c_void, offset: u64, buf: *mut u8, len: usize) -> i64 {
    catch_unwind(AssertUnwindSafe(|| {
        if ctx.is_null() || (buf.is_null() && len > 0) {
            return -1;
        }
        if len == 0 {
            return 0;
        }
        let file = unsafe { &*(ctx as *const DiscFile) };
        let out = unsafe { std::slice::from_raw_parts_mut(buf, len) };
        file.read_into(offset, out)
    }))
    .unwrap_or(-1)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn temp_file(bytes: &[u8]) -> (std::path::PathBuf, File) {
        let dir = std::env::temp_dir().join(format!("fbandroid-disc-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join(format!("f{}.bin", bytes.len()));
        File::create(&path).unwrap().write_all(bytes).unwrap();
        (path.clone(), File::open(path).unwrap())
    }

    #[test]
    fn reads_any_range_and_short_at_the_end() {
        let data: Vec<u8> = (0..10_000u32).map(|i| i as u8).collect();
        let (_, f) = temp_file(&data);
        let set = DiscSet::new(vec![DiscFile::new("track.bin", f).unwrap()]);
        let (name, size, ctx) = set.entries().next().unwrap();
        assert_eq!(unsafe { std::ffi::CStr::from_ptr(name) }.to_str().unwrap(), "track.bin");
        assert_eq!(size, 10_000);
        let mut buf = [0u8; 100];
        // Out of order, as a drive seeking: no seek state.
        assert_eq!(unsafe { read_trampoline(ctx, 5000, buf.as_mut_ptr(), 100) }, 100);
        assert_eq!(&buf[..], &data[5000..5100]);
        assert_eq!(unsafe { read_trampoline(ctx, 0, buf.as_mut_ptr(), 100) }, 100);
        assert_eq!(&buf[..], &data[..100]);
        assert_eq!(unsafe { read_trampoline(ctx, 9_950, buf.as_mut_ptr(), 100) }, 50, "short at the end");
        assert_eq!(unsafe { read_trampoline(ctx, 20_000, buf.as_mut_ptr(), 100) }, 0, "past the end");
        assert_eq!(unsafe { read_trampoline(std::ptr::null_mut(), 0, buf.as_mut_ptr(), 100) }, -1);
        assert_eq!(unsafe { read_trampoline(ctx, 0, std::ptr::null_mut(), 100) }, -1);
    }
}
