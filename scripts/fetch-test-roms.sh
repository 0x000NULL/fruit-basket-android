#!/usr/bin/env bash
# Downloads the golden test ROMs into $1 (default: build/test-roms), laid out like
# fruit-basket-ios/test-roms, and verifies each against a pinned sha256. For CI, where the
# fruit-basket-ios checkout isn't available; locally the sibling checkout is used instead.
#   scripts/fetch-test-roms.sh /tmp/test-roms && export FB_TEST_ROMS=/tmp/test-roms
#
# All are free test ROMs (MIT), the same files and commits fruit-basket-ios/test-roms/README.md
# lists. They are never committed here.
#
# The fruits' own test ROMs (Pear, Fig, Coconut, Kiwi, Cherry, Durian, Plum, Kumquat, Starfruit)
# come from fruit-basket-ios's committed test-roms/ folder; the sha256 pins are the check.
set -euo pipefail
out="${1:-build/test-roms}"

# path | sha256 | url
roms=(
  "gba/hello.gba|38aed48b67bc0f701e8aa222b0c3334bd306bd29888707bb7224d81f5576c264|https://raw.githubusercontent.com/jsmolka/gba-tests/a7113b6/ppu/hello.gba"
  "nes/AccuracyCoin.nes|4fe8c2bc9abc6f4d418da47b73f62cba89fcacd950fae763097a1681d650e839|https://raw.githubusercontent.com/100thCoin/AccuracyCoin/673ef55/AccuracyCoin.nes"
  "gb/dmg-acid2.gb|464e14b7d42e7feea0b7ede42be7071dc88913f75b9ffa444299424b63d1dff1|https://github.com/mattcurrie/dmg-acid2/releases/download/v1.0/dmg-acid2.gb"
  "gb/cgb-acid2.gbc|197fb0bcec544f0400527fc707e0a94f55435974986e6986b424ace5de81720e|https://github.com/mattcurrie/cgb-acid2/releases/download/v1.1/cgb-acid2.gbc"
  "snes/hdma-2100-glitch-2ch-0a.sfc|f017025218801ca4bd1ee4369c88921a48678130ef3bf54e15788bd2814f1074|https://gitlab.com/higan/snes-test-roms/-/raw/26e8aa9/undisbeliever-inidisp/hdma-2100-glitch-2ch-0a.sfc"
  # Pear's own MIT tests/roms/hello (hello.nds), from the pear v1.0.0 release. Named as in
  # fruit-basket-ios/test-roms/nds; NOTICE (the BlocksDS libraries inside the binary) and
  # LICENSE-pear travel with the ROM.
  "nds/pear-hello.nds|1fc2b9acbdb03ac1967e8506ad8db78e57d25d1dbdef472d64931064d2ceb301|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/nds/pear-hello.nds"
  "nds/NOTICE|064560a4677c6230fa5647e6eb69364390a07dbd5612e88fc7c1f08b39c2af70|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/nds/NOTICE"
  "nds/LICENSE-pear|dc6adc4ad5898e405648b8f95c70fd9354b58825d48cdbb26eb108680cbf997c|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/nds/LICENSE-pear"
  # Fig's own MIT test program (tests/roms/hello) and the test disc built from it (a cue, a
  # MODE2 data track and an audio track), from the fig v1.0.0 release. The disc sits in its own
  # folder, as a disc game does in the library. NOTICE covers libpsn00b inside HELLO.EXE.
  "ps1/fig-hello.exe|d1884142e58b63df5ce8b0b7e9f4fe074a067f7ad91f688cb42f904af1838b4e|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/ps1/fig-hello.exe"
  "ps1/fig-test-disc/fig-test-disc.cue|0fdfc2e36e18bdae80906e8cba24bdecff37a8b05a53c2c01cbe5b1293c5c242|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/ps1/fig-test-disc/fig-test-disc.cue"
  "ps1/fig-test-disc/fig-test-disc.track1.bin|c25e1a1ecd403cc0f1b142dfc4c485418bc56e6bfb9527215c6c6b6a5fd321b8|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/ps1/fig-test-disc/fig-test-disc.track1.bin"
  "ps1/fig-test-disc/fig-test-disc.track2.bin|3a1d1a712de3ce2f1273e4f4c15afc172bbd3c2093306ae2c0df2983e77ccd12|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/ps1/fig-test-disc/fig-test-disc.track2.bin"
  "ps1/NOTICE|0f9b87d2f7438ae519efbdf885f200f377c4cf562bb01775d4d65855d5f0302a|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/ps1/fig-test-disc.NOTICE.txt"
  "ps1/LICENSE-fig|dc6adc4ad5898e405648b8f95c70fd9354b58825d48cdbb26eb108680cbf997c|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/ps1/LICENSE-fig"
  # Coconut's own MIT test ROM (tests/roms/hello), from the coconut v1.0.0 release, named as in
  # fruit-basket-ios/test-roms/a26; its NOTICE and LICENSE travel with it.
  "a26/coconut-hello.a26|55765c959e278dfb25dd4d2f65644d395660eef2e4f6d013cbe49bf3b4a53a46|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/a26/coconut-hello.a26"
  "a26/coconut-hello.NOTICE.txt|26b8cbcc2c1e83164e8abd425d375c039ffeeb3d20f99c6aea2f0471858f1310|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/a26/coconut-hello.NOTICE.txt"
  "a26/LICENSE-coconut|63b7c10e80ab0a34566f991d81fc287538209b1b04a45f5fe24081a5a0896b15|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/a26/LICENSE-coconut"
  # Kiwi's own MIT HuCard test ROM (tests/roms/hello), from the kiwi v1.0.0 release, named like
  # Coconut's (kiwi-hello.pce); its NOTICE and LICENSE travel with it.
  "pce/kiwi-hello.pce|b5bd1cf3a07cf65b4f2e6ce5e504dc4cb4e6ec79391b7f891219e00c33fa0b8a|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/pce/kiwi-hello.pce"
  "pce/kiwi-hello.NOTICE.txt|fdee3a2ed768dcb911a138d55ea9583babde5aea60725705a174fff833b9ab94|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/pce/kiwi-hello.NOTICE.txt"
  "pce/LICENSE-kiwi|dc6adc4ad5898e405648b8f95c70fd9354b58825d48cdbb26eb108680cbf997c|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/pce/LICENSE-kiwi"
  # Cherry's own MIT Master System test ROM (tests/roms/hello), from the cherry v1.0.0 release,
  # named like the others (cherry-hello.sms); its NOTICE and LICENSE travel with it.
  "sms/cherry-hello.sms|a79049d16d4ba1303e49ebd4419bc2a617e0b9ddceb57533c824ca240210c1af|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/sms/cherry-hello.sms"
  "sms/cherry-hello.NOTICE.txt|42d97bef6c32ee696dc1a1877f726482ce7042bd5e74c434a167a21bc09635fb|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/sms/cherry-hello.NOTICE.txt"
  "sms/LICENSE-cherry|60427ca4ff6796cbc6cb620ceeca02187f6f4e9db3e92bda7119c59fe9a84201|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/sms/LICENSE-cherry"
  # Durian's own MIT test program (tests/roms/hello) as a .neo, the same chips as a set
  # (durianhello) and a clone of it (durianhelloc, its own P ROM only), from the durian v1.0.0
  # release; the NOTICE and LICENSE travel with them.
  "neo/durian-hello.neo|b4ef927d7354417505f14e8162e786672eac899a47a4be7b5a3dd50a6caeaae3|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/neo/durian-hello.neo"
  "neo/durian-hello.zip|b08d542ab6b86c0206f3a548e03776fbc8941644e21d0265f8a845387c85c754|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/neo/durian-hello.zip"
  "neo/durian-helloc.zip|0becebbad1689fa850f145641734eece620fab70956b5bd63f7528718281d2fd|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/neo/durian-helloc.zip"
  "neo/durian-hello.NOTICE.txt|847bfcfc884944b80aa3135acef425ff51a8a8cbd57fb560a65d5a6722a0ffe9|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/neo/durian-hello.NOTICE.txt"
  # Plum's own MIT Genesis test ROM (tests/roms/hello), from the plum v1.0.0 release; its LICENSE
  # travels with it (the release has no NOTICE: no third-party code inside).
  "md/plum-hello.md|f066a70330870227cd938eed457308c49c79d4908585f4240f2ac7d17a9c11ec|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/md/plum-hello.md"
  "md/LICENSE-plum|dc6adc4ad5898e405648b8f95c70fd9354b58825d48cdbb26eb108680cbf997c|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/md/LICENSE-plum"
  # Kumquat's own MIT PSP test program (tests/roms/bin/hello.pbp), from the kumquat v1.0.0
  # release, named like the others (kumquat-hello.pbp); the NOTICE (the pspsdk pieces inside the
  # binary) and LICENSE travel with it.
  "psp/kumquat-hello.pbp|7a424a616e83ef7f37df20977ae9cbb89c7b2e7bf3ba1206b12a58c1fbfbc112|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/psp/kumquat-hello.pbp"
  "psp/kumquat-hello.NOTICE.txt|28e20896bd3ba92b233663c7ba68c295cfdbe6bd4db389a73d62838076dabc0a|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/psp/kumquat-hello.NOTICE.txt"
  # Kumquat's stick test program (tests/roms/bin/stick.pbp at v1.0.0: a save through
  # sceUtilitySavedata), as iOS vendors it. The hello NOTICE covers it too (the same pspsdk pieces).
  "psp/kumquat-stick.pbp|9ad5b8d39b23877251f19febd4ad491d72f9c5e26cce0c5b2ef25254f5de863b|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/psp/kumquat-stick.pbp"
  "psp/LICENSE-kumquat|dc6adc4ad5898e405648b8f95c70fd9354b58825d48cdbb26eb108680cbf997c|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/psp/LICENSE-kumquat"
  # Starfruit's own MIT N64 test ROM (tests/roms/hello.z64, libdragon's open IPL3), from the
  # starfruit v1.0.0 release as starfruit-hello.z64; its LICENSE travels with it (the release has
  # no NOTICE).
  "n64/starfruit-hello.z64|1f57e456bdc9498d19d12ad522a5af4e9d89f1fbb078d5e2943b7aa79b3fea33|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/n64/starfruit-hello.z64"
  "n64/LICENSE-starfruit|dc6adc4ad5898e405648b8f95c70fd9354b58825d48cdbb26eb108680cbf997c|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/n64/LICENSE-starfruit"
  "neo/LICENSE-durian|dc6adc4ad5898e405648b8f95c70fd9354b58825d48cdbb26eb108680cbf997c|https://raw.githubusercontent.com/0x000NULL/fruit-basket-ios/main/test-roms/neo/LICENSE-durian"
)

for entry in "${roms[@]}"; do
  IFS='|' read -r path sum url <<<"$entry"
  dest="$out/$path"
  mkdir -p "$(dirname "$dest")"
  if [[ -f "$dest" ]] && echo "$sum  $dest" | sha256sum -c --status; then
    continue
  fi
  curl -sSfL --retry 3 -o "$dest.part" "$url"
  if ! echo "$sum  $dest.part" | sha256sum -c --status; then
    echo "::error::$path does not match its pinned sha256 ($url)" >&2
    rm -f "$dest.part"
    exit 1
  fi
  mv "$dest.part" "$dest"
done
echo "test ROMs in $out"
