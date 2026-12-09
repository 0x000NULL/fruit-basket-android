# Security

Please report a security problem privately, with the **Report a vulnerability** button on this
repository's **Security** tab, rather than in a public issue.

Fruit Basket for Android reads files it cannot trust: cartridge images, disc images and their
cue sheets, zip archives, Neo Geo zip sets, battery saves, memory cards and save states, and the
update manifest (minisign-signed) and the APK it names (checked against the manifest's size and
SHA-256, its package and its signing key before it is installed). A crash, hang or memory error that a crafted file can
cause is worth reporting, as is any way to make the updater install something unsigned.
