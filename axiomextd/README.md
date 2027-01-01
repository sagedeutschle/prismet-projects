# Axiom Conquest Smoother

Two [Axiom extension experiments](https://prismet.xyz/work/axiomextd.html) from April 2026 use a Smart Paste tool to smooth transitions between directional blocks. Each folder is an independent Fabric client mod.

- [Claude variant](claude/axiomextd-claude) contains 21 Java source files, including the surface pattern generator and wall surface analyzer.
- [Codex variant](codex/axiomextd) contains 19 Java source files, with its own neighborhood planning and placement logic.

Both target Minecraft 1.20.1 and Java 17. Each folder contains its Gradle settings and Fabric metadata. The build expects compatible Axiom Client API and Axiom JARs in a local `libs/` folder alongside `build.gradle`. Supply those dependencies and use a Gradle installation compatible with Fabric Loom 1.8.

The original Fabric descriptors declare MIT for the extensions. External dependencies, packaged builds and Gradle wrappers are excluded. The source inventory and mixin targets were checked. Neither mod was built or tested in-game.
