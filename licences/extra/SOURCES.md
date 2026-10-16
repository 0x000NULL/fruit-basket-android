# Where the files in licences/extra came from

Each folder holds the upstream licence files of a crate whose published package carries none
(or, for `fbandroid` and `rust-std`, of an entry Cargo cannot see). Fetched 2026-10-16.

| Folder | Files | Upstream |
|---|---|---|
| `chd` | `LICENSE.md` (BSD-3-Clause) | https://github.com/SnowflakePowered/chd-rs/blob/master/LICENSE.md |
| `jni` | `LICENSE-MIT`, `LICENSE-APACHE` | https://github.com/jni-rs/jni-rs (master) |
| `rust-std` | `LICENSE-MIT`, `LICENSE-APACHE` | https://github.com/rust-lang/rust (master) |
| `fbandroid` | `LICENSE` (MIT) | Fruit Basket's own licence, as in the launcher repo |

`licences/spdx/Apache-2.0.txt` is the Apache License 2.0 text as AndroidX ships it
(`META-INF/androidx/activity/activity/LICENSE.txt` in activity 1.13.0): the text for a Maven
module whose AAR or JAR carries none (the Kotlin Multiplatform root modules), identical to the
others so it dedupes.

`jni-sys-macros` and `rusty_h264-common` borrow the files of `jni-sys` and `rusty_h264-decoder`
(the same upstream repos) through `same-as` in `licences/notes.toml`.
