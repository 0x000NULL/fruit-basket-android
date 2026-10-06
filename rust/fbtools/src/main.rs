//! `fbtools keygen <dir>`: writes `<dir>/test.pub` (the base64 key) and `<dir>/test.key`.
//! `fbtools sign <key> <file>...`: writes `<file>.minisig` beside each file.
//!
//! For trying a debug build against a local update.json: serve it with its .minisig and the
//! APK, then point the debug overrides (Settings › About, debug builds only) at it.

use std::path::Path;
use std::process::ExitCode;
use std::{env, fs};

fn main() -> ExitCode {
    let args: Vec<String> = env::args().skip(1).collect();
    match args.iter().map(String::as_str).collect::<Vec<_>>().as_slice() {
        ["keygen", dir] => {
            let (pk, sk) = fbtools::keypair();
            let dir = Path::new(dir);
            fs::create_dir_all(dir).expect("create dir");
            fs::write(dir.join("test.pub"), format!("{pk}\n")).expect("write test.pub");
            fs::write(dir.join("test.key"), sk).expect("write test.key");
            println!("{pk}");
            ExitCode::SUCCESS
        }
        ["sign", key, files @ ..] if !files.is_empty() => {
            let sk = fs::read_to_string(key).expect("read key");
            for file in files {
                let data = fs::read(file).expect("read file");
                fs::write(format!("{file}.minisig"), fbtools::sign(&sk, &data)).expect("write .minisig");
            }
            ExitCode::SUCCESS
        }
        _ => {
            eprintln!("usage: fbtools keygen <dir> | fbtools sign <key> <file>...");
            ExitCode::FAILURE
        }
    }
}
