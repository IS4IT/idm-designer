# com.brummelhook.dirxml.sitelistfix

A small Eclipse plugin for Designer (all platforms, Java 8, not specific to the
arm64 conversion). It removes the exclusion list (`list`) from the packages site
(`file:packages/eclipse/`) in `configuration/org.eclipse.update/platform.xml`.

## The problem

Designer patches and package installations fill this list, often with hundreds of
entries:

```xml
<site enabled="true" list="plugins/…/,plugins/…/" policy="USER-EXCLUDE" updateable="true" url="file:packages/eclipse/">
```

Designer keeps working, but starts much slower. Removing the `list` attribute from
this site makes startup fast again. Designer loads the packages itself; an
installation whose `platform.xml` has no packages site at all loads them just the
same. Leave the `platform:/base/` site alone: its list excludes the plugins that
patches have superseded.

## How it works

- After startup (`org.eclipse.ui.startup`) and at shutdown (bundle stop), the
  plugin checks the update configurator's sites through its public API
  (`ConfiguratorUtils`, `IPlatformConfiguration`). If the packages site has a
  `USER-EXCLUDE` list, the plugin empties it and saves the configuration.
- It changes the configurator's in-memory state, not the file: the configurator
  rewrites `platform.xml` from that state at shutdown, so editing the file from a
  plugin would not last.
- The `platform:/base/` site is never changed.
- Every cleanup is logged as an INFO entry in the workspace's `.metadata/.log`.
- Plugins only run after the configurator has read the file, so the first start
  after a patch is still slow; from the second start on it isn't.
- No OpenText code is changed; the plugin only uses Eclipse APIs and the
  `org.eclipse.ui.startup` extension point.

## Install

Put `com.brummelhook.dirxml.sitelistfix_1.0.0.jar` into the installation's
`plugins/` folder and restart Designer. This needs `-clean` in `Designer.ini`,
which is how Designer ships. Keep it there: without `-clean`, Designer can
silently open the default workspace instead of the last one used, and ignore
*File → Switch Workspace*. An arm64 copy built with `convert.sh` takes the jar
over from the x86 installation.

To switch it off: add `-Dcom.brummelhook.dirxml.sitelistfix.disabled=true` after
`-vmargs` in `Designer.ini`, or remove the jar.

## Build

```bash
./build.sh <designer-installation> [output-dir]
```

Compiles with `javac` from the installation's `jre/` (Java 8), or otherwise from
the `PATH` with `--release 8`, and puts the jar into this folder.

## Test

2026-12-04, Designer 4.10.1 x86 under Rosetta, macOS 27.2: packages site with one
entry (FormBuilder, from the 4.10.1 patch). After startup the `list` was gone,
the rest of the file unchanged (`diff`), INFO entry in the log; after quitting,
still no `list`.
