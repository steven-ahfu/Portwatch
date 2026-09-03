# JetBrains Mono

The font binary itself lives at
`app/src/main/res/font/jetbrains_mono_collection.ttc` (a 32-face collection),
because `res/font` is where Android resolves `@font/jetbrains_mono`. Only the
licence lives here, mirroring `app/fonts/inter/`.

Used for the log viewer and for monospaced facts (mounts, ports, container
ids). Licensed under the SIL Open Font License 1.1 — see `OFL.txt`. The
collection also carries its copyright, licence and licence URL in its own name
table, which `fdroid scanner` and any downstream redistributor can read.
