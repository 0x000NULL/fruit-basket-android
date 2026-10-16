#!/usr/bin/env python3
"""Writes the Licences screen's notices.json (schema 1), or checks that it is current.

One script for both apps: it lives in fruit-basket-ios (scripts/gen-licences.py) and
fruit-basket-android carries a byte-identical copy; each repo's CI checks the copy's hash and
runs --check.

Rust: `cargo metadata --locked --filter-platform <target>` for every --target, from the --root
crate, following normal dependencies only. Proc-macros are dropped with everything reachable
only through them (they run in the compiler, nothing of them is linked). Each core (a git
package from a repo named in licences/notes.toml [cores]) becomes one "core" entry per fruit; every
other crate one "crate" entry, its versions merged.

Licence texts come from the package's own files (license_file, LICENSE*, LICENCE*, COPYING*,
NOTICE*, UNLICENSE*, a LICENSES folder), from the git checkout's root for a core, else from
licences/extra/<crate>/ or notes.toml [extra] same-as. Files are classified by their content, not
their name. From an SPDX expression the first offer whose every licence has a text is shipped,
preferring MIT, then Zlib, BSD, ISC, Unlicense, Apache-2.0.

Data compiled into a core (include_bytes!/include_str! of a non-.rs file) must be acknowledged in
notes.toml [data]: either own = true, or a licence and a credit line, which becomes a "data" entry.

Platform entries (Rust std, fonts, Maven modules) come in through --extra JSON files: {"entries":
[...]}, each entry in the output shape except that texts/notices are lists of {"file": path,
relative to the JSON file} or {"text": str}.

Fails (exit 1) on a crate without a text, an unacknowledged data file, an unmapped core repo, or,
with --check, an out-of-date output.
"""

from __future__ import annotations

import argparse
import difflib
import hashlib
import json
import os
import re
import subprocess
import sys
import tomllib
from pathlib import Path

SCHEMA = 1
KIND_ORDER = ["core", "std", "crate", "data", "font", "maven"]
# The order in which offered licences are preferred: least obligation first.
PREFERENCE = ["MIT", "Zlib", "BSD-2-Clause", "BSD-3-Clause", "0BSD", "ISC", "Unlicense", "Apache-2.0", "Unicode-3.0"]
LICENCE_FILE = re.compile(r"^(LICEN[CS]E|COPYING|NOTICE|UNLICENSE|COPYRIGHT)", re.I)
INCLUDE = re.compile(r"include_(?:bytes|str)!\(\s*\"([^\"]+)\"\s*\)")

errors: list[str] = []


def fail(msg: str) -> None:
    errors.append(msg)


# ---------------------------------------------------------------------------------------------
# Texts


def normalise(text: str) -> str:
    text = text.replace("\r\n", "\n").replace("\r", "\n").lstrip("﻿")
    lines = [line.rstrip() for line in text.split("\n")]
    while lines and not lines[0]:
        lines.pop(0)
    while lines and not lines[-1]:
        lines.pop()
    return "\n".join(lines) + "\n"


def text_id(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:12]


def classify(text: str) -> str | None:
    """The SPDX id a licence file's text is, or None (a pointer, a summary, a notice)."""
    t = " ".join(text.split())
    if "Apache License" in t and "Version 2.0" in t and "TERMS AND CONDITIONS" in t:
        return "Apache-2.0"
    if "Permission is hereby granted, free of charge" in t:
        return "MIT"
    if "This is free and unencumbered software released into the public domain" in t:
        return "Unlicense"
    if "UNICODE LICENSE V3" in t.upper() or ("Unicode, Inc" in t and "Permission is hereby granted" in t):
        return "Unicode-3.0"
    if "Redistribution and use in source and binary forms" in t:
        if "endorse or promote" in t:
            return "BSD-3-Clause"
        return "BSD-2-Clause"
    if "This notice may not be removed or altered from any source distribution" in t:
        return "Zlib"
    if "Permission to use, copy, modify, and/or distribute this software for any purpose" in t:
        return "ISC" if "provided that the above copyright notice" in t else "0BSD"
    return None


# "Copyright" followed by a (c)/© mark or a year, or a bare mark followed by a year: not the
# licences' own uses of the word ("Copyright Holder", Apache's "(c) You must retain").
COPYRIGHT = re.compile(r"^\s*(?:Copyright\s*(?:\(c\)|©)|Copyright\s+\d|(?:\(c\)|©)\s*\d)", re.I)
TEMPLATE = re.compile(r"\[yyyy\]|<year>|\{yyyy\}|<copyright holders>|\[name of copyright owner\]|"
                      r"Copyright notice|copyright notices|copyright statement|copyright license", re.I)


def copyright_lines(texts: list[str]) -> list[str]:
    out: list[str] = []
    for text in texts:
        for line in text.split("\n"):
            if COPYRIGHT.match(line) and not TEMPLATE.search(line):
                line = re.sub(r"\s+", " ", line.strip()).rstrip(".")
                line = re.sub(r"\s*All rights reserved$", "", line, flags=re.I).rstrip(".,")
                if line not in out:
                    out.append(line)
    return out


def read_text(path: Path) -> str:
    raw = path.read_bytes()
    try:
        return normalise(raw.decode("utf-8"))
    except UnicodeDecodeError:
        return normalise(raw.decode("cp1252", errors="replace"))


def licence_files(directory: Path) -> list[Path]:
    found: list[Path] = []
    if not directory.is_dir():
        return found
    for entry in sorted(directory.iterdir(), key=lambda p: p.name):
        if not LICENCE_FILE.match(entry.name):
            continue
        if entry.is_file():
            found.append(entry)
        elif entry.is_dir():
            found.extend(sorted((p for p in entry.iterdir() if p.is_file()), key=lambda p: p.name))
    return found


# ---------------------------------------------------------------------------------------------
# SPDX expressions


def parse_spdx(expr: str):
    """('OR'|'AND', [children]) or an id. '/' is the old spelling of OR."""
    tokens = re.findall(r"\(|\)|[A-Za-z0-9.+\-]+", expr.replace("/", " OR "))
    pos = 0

    def parse_or():
        nonlocal pos
        node = [parse_and()]
        while pos < len(tokens) and tokens[pos].upper() == "OR":
            pos += 1
            node.append(parse_and())
        return node[0] if len(node) == 1 else ("OR", node)

    def parse_and():
        nonlocal pos
        node = [parse_atom()]
        while pos < len(tokens) and tokens[pos].upper() == "AND":
            pos += 1
            node.append(parse_atom())
        return node[0] if len(node) == 1 else ("AND", node)

    def parse_atom():
        nonlocal pos
        tok = tokens[pos]
        pos += 1
        if tok == "(":
            node = parse_or()
            pos += 1  # ')'
            return node
        return tok

    return parse_or()


def offers(node) -> list[list[str]]:
    """Every way to satisfy the expression, as lists of ids."""
    if isinstance(node, str):
        return [[node]]
    op, children = node
    if op == "OR":
        return [o for c in children for o in offers(c)]
    result: list[list[str]] = [[]]
    for c in children:
        result = [r + o for r in result for o in offers(c)]
    return result


def rank(ids: list[str]) -> tuple:
    return tuple(sorted(PREFERENCE.index(i) if i in PREFERENCE else len(PREFERENCE) for i in ids))


# ---------------------------------------------------------------------------------------------
# Cargo


def cargo_metadata(manifest: Path, target: str) -> dict:
    out = subprocess.run(
        ["cargo", "metadata", "--format-version", "1", "--locked", "--filter-platform", target,
         "--manifest-path", str(manifest)],
        check=True, capture_output=True, text=True, encoding="utf-8",
    )
    return json.loads(out.stdout)


def is_proc_macro(pkg: dict) -> bool:
    return any("proc-macro" in t["kind"] for t in pkg["targets"])


def closure(meta: dict, root_name: str) -> tuple[dict, dict, str]:
    """The linked packages (id -> package) and their linked deps (id -> [ids]), and the root's id."""
    pkgs = {p["id"]: p for p in meta["packages"]}
    nodes = {n["id"]: n for n in meta["resolve"]["nodes"]}
    roots = [i for i in meta["workspace_members"] if pkgs[i]["name"] == root_name]
    if not roots:
        sys.exit(f"gen-licences: no workspace member named {root_name}")
    root = roots[0]
    linked: dict = {}
    edges: dict = {}
    stack = [root]
    while stack:
        i = stack.pop()
        if i in linked:
            continue
        linked[i] = pkgs[i]
        edges[i] = []
        for d in nodes[i]["deps"]:
            if not any(k["kind"] is None for k in d["dep_kinds"]):
                continue
            if is_proc_macro(pkgs[d["pkg"]]):
                continue
            edges[i].append(d["pkg"])
            stack.append(d["pkg"])
    return linked, edges, root


def git_repo(pkg: dict) -> str | None:
    """The repo name of a git package: 'GBA_Emulator' from git+https://github.com/x/GBA_Emulator?rev=..."""
    src = pkg.get("source") or ""
    if not src.startswith("git+"):
        return None
    url = src[4:].split("?")[0].split("#")[0].rstrip("/")
    return url.rsplit("/", 1)[-1].removesuffix(".git")


def checkout_root(manifest_dir: Path) -> Path:
    d = manifest_dir
    while True:
        if (d / ".git").exists() or (d / "Cargo.lock").exists() and d != manifest_dir:
            return d
        if d.parent == d:
            return manifest_dir
        d = d.parent


# ---------------------------------------------------------------------------------------------


class Texts:
    def __init__(self) -> None:
        self.by_id: dict[str, str] = {}

    def add(self, text: str) -> str:
        text = normalise(text)
        tid = text_id(text)
        self.by_id[tid] = text
        return tid


def choose(name: str, expr: str, files: list[Path]) -> tuple[str, list[str], list[str]] | None:
    """(chosen expression, licence texts, notice texts) for a package, or None."""
    by_id: dict[str, list[str]] = {}
    notices: list[str] = []
    for f in files:
        text = read_text(f)
        if f.name.upper().startswith("NOTICE"):
            notices.append(text)
            continue
        lid = classify(text)
        if lid:
            by_id.setdefault(lid, [])
            if text not in by_id[lid]:
                by_id[lid].append(text)
    try:
        options = offers(parse_spdx(expr))
    except (IndexError, ValueError):
        fail(f"{name}: cannot parse licence expression {expr!r}")
        return None
    for ids in sorted(options, key=rank):
        if all(i in by_id for i in ids):
            ids = list(dict.fromkeys(ids))
            return " AND ".join(ids), [t for i in ids for t in by_id[i]], notices
    return None


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--manifest-path", default="rust/Cargo.toml", help="the Cargo workspace (default rust/Cargo.toml)")
    ap.add_argument("--root", required=True, help="the app's root crate (fbandroid, fbcore)")
    ap.add_argument("--target", action="append", required=True, help="a target triple; repeat for each")
    ap.add_argument("--licences", default="licences", help="the folder with notes.toml and extra/ (default licences)")
    ap.add_argument("--extra", action="append", default=[], help="a JSON file of platform entries; repeatable")
    ap.add_argument("--out", required=True, help="the notices.json to write or check")
    ap.add_argument("--check", action="store_true", help="fail if --out is not what would be written")
    args = ap.parse_args()

    licences = Path(args.licences)
    notes = tomllib.loads((licences / "notes.toml").read_text(encoding="utf-8"))
    cores: dict[str, str] = notes.get("cores", {})
    extra_notes: dict = notes.get("extra", {})
    data_notes: dict = notes.get("data", {})
    root_note: dict = notes.get("root", {})
    git_crates: list[str] = notes.get("git-crates", [])

    linked: dict = {}
    edges: dict = {}
    root_id = None
    for target in args.target:
        meta = cargo_metadata(Path(args.manifest_path), target)
        l, e, root_id = closure(meta, args.root)
        linked.update(l)
        for k, v in e.items():
            edges[k] = sorted(set(edges.get(k, [])) | set(v))
    by_name = {}
    for p in linked.values():
        by_name.setdefault(p["name"], p)

    def fruit_of(pkg: dict) -> str | None:
        repo = git_repo(pkg)
        if repo is None or pkg["name"] in git_crates:
            return None
        return cores.get(repo)

    # Which fruits each crate is linked for.
    used_by: dict[str, set[str]] = {i: set() for i in linked}
    for i, pkg in linked.items():
        fruit = fruit_of(pkg)
        if fruit is None:
            continue
        stack = [i]
        seen = set()
        while stack:
            j = stack.pop()
            if j in seen:
                continue
            seen.add(j)
            used_by[j].add(fruit)
            stack.extend(edges.get(j, []))

    texts = Texts()
    entries: list[dict] = []

    def entry(name, versions, licence, chosen, licence_texts, notice_texts, used, kind, credit=None, copyright=None,
              authors=()):
        if copyright is None:
            copyright = copyright_lines(licence_texts + notice_texts)
            # No copyright line in the texts: credit the package's authors instead.
            names = [n for n in (re.sub(r"\s*<[^>]*>", "", a).strip() for a in authors) if n]
            if not copyright and names:
                copyright = ["Authors: " + ", ".join(names)]
        return {
            "name": name,
            "versions": versions,
            "licence": licence,
            "chosen": chosen,
            "copyright": copyright,
            "texts": [texts.add(t) for t in licence_texts],
            "notices": [texts.add(t) for t in notice_texts],
            "usedBy": sorted(used),
            "kind": kind,
            "credit": credit,
        }

    def files_for(pkg: dict, seen: set | None = None) -> list[Path]:
        name = pkg["name"]
        mdir = Path(pkg["manifest_path"]).parent
        files: list[Path] = []
        if pkg.get("license_file"):
            lf = mdir / pkg["license_file"]
            if lf.is_file():
                files.append(lf)
        files += [f for f in licence_files(mdir) if f not in files]
        if not files and git_repo(pkg):
            files = licence_files(checkout_root(mdir))
        if not files and (licences / "extra" / name).is_dir():
            files = licence_files(licences / "extra" / name)
        if not files and name in extra_notes and "same-as" in extra_notes[name]:
            other = by_name.get(extra_notes[name]["same-as"])
            seen = (seen or set()) | {name}
            if other is None or other["name"] in seen:
                fail(f"{name}: same-as {extra_notes[name]['same-as']} is not a linked crate")
            else:
                files = files_for(other, seen)
        return files

    # Cores: one entry per fruit, the repo's licence, every package of the repo merged.
    core_pkgs: dict[str, list[dict]] = {}
    for i, pkg in linked.items():
        repo = git_repo(pkg)
        if repo is None or pkg["name"] in git_crates:
            continue
        fruit = cores.get(repo)
        if fruit is None:
            fail(f"{pkg['name']}: git repo {repo} is neither in notes.toml [cores] nor in git-crates")
            continue
        core_pkgs.setdefault(fruit, []).append(pkg)

    for fruit, pkgs in sorted(core_pkgs.items()):
        pkgs.sort(key=lambda p: p["name"])
        lic = pkgs[0]["license"] or ""
        files = licence_files(checkout_root(Path(pkgs[0]["manifest_path"]).parent))
        got = choose(fruit, lic, files)
        if got is None:
            fail(f"{fruit}: no licence text for {lic!r} in its repo")
            continue
        chosen, lt, nt = got
        versions = sorted({p["version"] for p in pkgs})
        e = entry(fruit, versions, lic, chosen, lt, nt, {fruit}, "core")
        e["credit"] = notes.get("core-credits", {}).get(fruit)
        entries.append(e)

        # The data files compiled into the fruit's crates.
        for p in pkgs:
            root = checkout_root(Path(p["manifest_path"]).parent)
            src = Path(p["manifest_path"]).parent / "src"
            for rs in sorted(src.rglob("*.rs")):
                for m in INCLUDE.finditer(rs.read_text(encoding="utf-8", errors="replace")):
                    target = (rs.parent / m.group(1)).resolve()
                    if target.suffix == ".rs":
                        continue
                    key = target.relative_to(root.resolve()).as_posix()
                    # Fixtures (the repo's tests/ or benches/) are only included by #[cfg(test)] code.
                    if key.split("/")[0] in ("tests", "benches"):
                        continue
                    note = data_notes.get(key)
                    if note is None:
                        fail(f"{fruit}: {key} is compiled in (include_*! in {rs.name}) but not in notes.toml [data]")
                        continue
                    if note.get("own"):
                        continue
                    entries.append(entry(
                        note.get("name", key), [], note["licence"], note["licence"], [], [], {fruit}, "data",
                        credit=note["credit"], copyright=note.get("copyright", []),
                    ))

    # The root crate.
    root_pkg = linked[root_id]
    files = files_for(root_pkg)
    got = choose(root_pkg["name"], root_pkg["license"] or "", files)
    if got is None:
        fail(f"{root_pkg['name']}: no licence text (licences/extra/{root_pkg['name']}/)")
    else:
        chosen, lt, nt = got
        # No version from Cargo: the root crate's is the workspace's placeholder, not the app's,
        # which Settings shows next to the Licences link anyway.
        e = entry(root_note.get("name", root_pkg["name"]), [root_note["version"]] if "version" in root_note else [],
                  root_pkg["license"], chosen, lt, nt, set(), "core", credit=root_note.get("credit"))
        e["root"] = True
        entries.append(e)

    # Every other crate, versions merged by name.
    crates: dict[str, list[dict]] = {}
    for i, pkg in linked.items():
        if i == root_id or fruit_of(pkg) is not None:
            continue
        crates.setdefault(pkg["name"], []).append((i, pkg))
    for name, items in sorted(crates.items()):
        lic = items[0][1]["license"]
        if any(p["license"] != lic for _, p in items):
            fail(f"{name}: its versions declare different licences")
        if not lic:
            fail(f"{name}: no licence declared in Cargo.toml")
            continue
        lt_all: list[str] = []
        nt_all: list[str] = []
        chosen_all = None
        for _, p in items:
            got = choose(name, lic, files_for(p))
            if got is None:
                fail(f"{name} {p['version']}: no licence text for {lic!r} (add licences/extra/{name}/ or [extra] same-as)")
                continue
            chosen, lt, nt = got
            chosen_all = chosen_all or chosen
            lt_all += [t for t in lt if t not in lt_all]
            nt_all += [t for t in nt if t not in nt_all]
        if chosen_all is None:
            continue
        used = set().union(*(used_by[i] for i, _ in items))
        versions = sorted({p["version"] for _, p in items}, key=lambda v: [int(x) if x.isdigit() else x for x in re.split(r"[.+-]", v)])
        authors = list(dict.fromkeys(a for _, p in items for a in p.get("authors", [])))
        entries.append(entry(name, versions, lic, chosen_all, lt_all, nt_all, used, "crate", authors=authors))

    # Platform entries.
    for extra in args.extra:
        path = Path(extra)
        doc = json.loads(path.read_text(encoding="utf-8"))

        def load(items):
            out = []
            for it in items:
                if "file" in it:
                    out.append(read_text(path.parent / it["file"]))
                else:
                    out.append(normalise(it["text"]))
            return out

        for x in doc["entries"]:
            if x.get("kind") not in KIND_ORDER:
                fail(f"{path}: {x.get('name')}: kind must be one of {KIND_ORDER}")
                continue
            lt = load(x.get("texts", []))
            nt = load(x.get("notices", []))
            if not lt:
                fail(f"{path}: {x['name']}: no licence text")
            e = entry(x["name"], list(x.get("versions", [])), x["licence"], x.get("chosen", x["licence"]), lt, nt,
                      set(x.get("usedBy", [])), x["kind"], credit=x.get("credit"), copyright=x.get("copyright"))
            entries.append(e)

    if errors:
        for e in errors:
            print(f"gen-licences: {e}", file=sys.stderr)
        return 1

    entries.sort(key=lambda e: (KIND_ORDER.index(e["kind"]), not e.get("root", False), e["name"].lower(), e["name"]))
    used_texts = {t for e in entries for t in e["texts"] + e["notices"]}
    doc = {"schema": SCHEMA, "entries": entries, "texts": {k: v for k, v in texts.by_id.items() if k in used_texts}}
    out_text = json.dumps(doc, indent=2, sort_keys=True, ensure_ascii=False) + "\n"

    out = Path(args.out)
    if args.check:
        current = out.read_text(encoding="utf-8") if out.exists() else ""
        if current != out_text:
            diff = difflib.unified_diff(current.splitlines(), out_text.splitlines(), str(out), "generated", lineterm="", n=1)
            print("\n".join(list(diff)[:80]), file=sys.stderr)
            print(f"gen-licences: {out} is out of date; run scripts/gen-licences.py (or ./gradlew generateLicences) and commit it",
                  file=sys.stderr)
            return 1
        print(f"gen-licences: {out} is current ({len(entries)} entries, {len(doc['texts'])} texts)")
        return 0
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "w", encoding="utf-8", newline="") as f:
        f.write(out_text)
    print(f"gen-licences: wrote {out} ({len(entries)} entries, {len(doc['texts'])} texts)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
