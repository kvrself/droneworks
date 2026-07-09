# Droneworks

Droneworks is a NeoForge 1.21.1 addon frame for Aeronautics.

## Project

- Mod id: `droneworks`
- Main class: `com.lowtierchud.droneworks.Droneworks`
- Author: `lowtierchud`
- Minecraft: `1.21.1`
- NeoForge: `21.1.209`
- Java: `21`

## Aeronautics dependency

`src/main/templates/META-INF/neoforge.mods.toml` declares `aeronautics` as a required runtime dependency.

For development, put the matching Aeronautics dev jar in `libs/`, set `aeronautics_version` in `gradle.properties`, and uncomment the file dependency lines in `build.gradle`.

## Common commands

```sh
gradle build
gradle runClient
gradle runServer
```

If you want a wrapper, run:

```sh
gradle wrapper --gradle-version 8.12.1
```
