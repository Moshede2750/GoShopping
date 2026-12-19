# Fenestra UI 1.3.1

Install `fenestraui-neoforge-1.3.1.jar` on Minecraft Java 1.21.1 with NeoForge 21.1.268 and Java 21. Use the main jar on the client and on servers hosting dependent mods. The library can run independently. See [setup and example](README.md) and [public API](docs/PUBLIC_API.md).

This compatible release provides retained regions, responsive window fitting, focus reveal, captions and non-obstructing feedback alongside virtual tables, charts, canvas, node boards, rich text, conversations and item picking. Four themes include Glass with backdrop blur and an opaque High Contrast option. Bundled fonts include OFL texts. Material shaders use the library namespace and support fallback.

The release audit kept the existing Maven artifacts after verifying identical main, sources and Javadoc jars. Automated checks exercised the standalone gallery in English and Simplified Chinese, 10,000 virtual rows, a resource reload, the Storybook consumer and Go Shopping. See [testing](docs/TESTING.md).

Material and blur quality depend on hardware and resource packs. The [manual checklist](docs/QA_CHECKLIST.md) covers native input, assistive devices, fullscreen changes, graphics drivers and third-party rendering stacks. Use the [compatibility guide](docs/COMPATIBILITY.md) for fallback behavior.
