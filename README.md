# AntiGhostTotem

Paper 1.21 plugin that reduces totem "ghosting" (client/server desync around totem pops).

- Resyncs inventories during combat
- Verifies every totem pop consumes the totem
- Short grace window after a pop so the re-equip packet can arrive (configurable, ping-aware)

## Build

Locally: `mvn package` (JDK 21) -> `target/AntiGhostTotem-1.0.0.jar`

On GitHub: every push runs the **Build** workflow. Download the jar from the run's **Artifacts**.
Push a tag (`git tag v1.0.0 && git push origin v1.0.0`) to publish it as a Release.
