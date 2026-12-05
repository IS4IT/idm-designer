# designer-arm64

Run **OpenText (NetIQ) Designer for Identity Manager** natively on Apple Silicon
Macs, without Rosetta and without a virtual machine.

Designer ships for macOS as an x86_64 application (Eclipse 4.4, Java 8) and only
runs through Rosetta, which macOS 28 no longer provides. `convert.sh` builds a
native arm64 copy from your existing x86 installation, including FormBuilder.
The original installation stays untouched and remains your fallback.

## Usage and licensing notes

- This conversion is **not supported by OpenText**. Use it at your own risk and
  without warranty (see `LICENSE`); keep the x86 installation as a fallback.
- You need a **valid license** for Designer / Identity Manager. The script works
  only on your own licensed installation and leaves it unchanged. This repository
  contains and distributes no OpenText software.
- **Do not redistribute the converted installation** (not as a zip, not via
  shares): it contains OpenText software. Everyone builds their own copy.
- The open source components (Azul Zulu, Eclipse SWT and themes, Electron) are downloaded
  directly from their publishers, verified by SHA-256, and are subject to their
  respective licenses.
- OpenText, NetIQ, Micro Focus, Identity Manager and Designer are trademarks of
  their respective owners.
- [`METHOD.md`](METHOD.md) describes how we get there, step by step.

## Quick start

```
git clone https://github.com/IS4IT/idm-designer.git
cd idm-designer
plugins/designer-arm64/skills/netiq-designer-arm64/scripts/convert.sh \
    /Applications/Designer ~/Applications/Designer-arm64
open ~/Applications/Designer-arm64/Designer.app
```

Requirements: an Apple Silicon Mac, an existing x86 Designer installation, and
about 290 MB of downloads. The source is only read. The target goes into your
own `~/Applications`, so no admin rights are needed. It is built with APFS
clones and needs little extra disk space. Run `convert.sh --help` for options.

How it works, which versions it was used with, how to rebuild after a Designer
patch and which log messages are harmless: see
[`SKILL.md`](plugins/designer-arm64/skills/netiq-designer-arm64/SKILL.md).

## Dark mode

Unlike the x86 original, the arm64 copy follows macOS dark mode. `convert.sh`
therefore adds the Eclipse themes, which Designer lacks, and a small plugin that
keeps Designer's own editors readable with the Eclipse Dark theme (Policy
Builder, Argument Builder, XML/XSLT colors). Choose Preferences → General →
Appearance → Theme: **Dark**. Details:
[`darktheme/README.md`](plugins/designer-arm64/skills/netiq-designer-arm64/scripts/darktheme/README.md).

## Faster startup after patches (all platforms)

Designer patches and package installations often leave a long exclusion list on
the packages site in `configuration/org.eclipse.update/platform.xml`, which slows
down every start. The small plugin in [`sitelistfix/`](sitelistfix/README.md)
removes it automatically. It isn't specific to the arm64 conversion and works on
Windows and Linux too.

## Parcel Service (all platforms)

Parcel Service is a Designer plug-in for managing IDM package repositories
(online update sites) and the packages installed in Designer: browse all
packages in one table, copy, move, install and remove them, resolve
dependencies, and check repositories for inconsistencies.

It is published here as a binary only; its source code is not part of this
repository.

1. Download `com.brummelhook.dirxml.repomanager_<version>.jar` from the
   [latest Parcel Service release](https://github.com/IS4IT/idm-designer/releases).
2. Copy it into the `plugins` folder of your Designer installation and restart
   Designer.
3. Open *Window – Show View – Other... – IS4IT – Parcel Service*.

Parcel Service checks for updates once a day at
`https://raw.githubusercontent.com/IS4IT/idm-designer/tools/updates` and verifies downloads against
the SHA-256 checksums listed there. To report a problem, use *Preferences –
IS4IT – Parcel Service – Report a Problem...*; it opens a new issue here with
the versions filled in.

## Use with Claude Code

This repository is also a Claude Code plugin marketplace with a single skill:

```
/plugin marketplace add IS4IT/idm-designer
/plugin install designer-arm64@designer-arm64
```

Update later with `/plugin marketplace update designer-arm64`.

## License

MIT, see `LICENSE`. The license covers the scripts, code and documentation in this
repository and the released Parcel Service binaries, not Designer or the
downloaded open source components.
