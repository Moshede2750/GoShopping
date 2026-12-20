# Go Shopping · G1 Canopy

![Go Shopping social preview](social-1200x630.png)

## Release artwork

After release approval, upload the [512 px icon](icon-512.png) or [1024 px icon](icon-1024.png) at the size the project listing accepts. Keep the entire square and its transparent margins. Use the [1920 × 1080 cover](cover-1920x1080.png) in the README and for a 16:9 release banner. Where social preview images are supported, choose the [1200 × 630 crop](social-1200x630.png). Check each preview before saving. These are manual uploads. Gradle only packages runtime textures.

## Game resources

The Storefront header reserves 16 logical units. Both Light and Dark use the same untinted artwork. The renderer selects a texture from the effective pixel density after canvas fitting.

| Effective scale | Texture | Artwork |
|---|---|---|
| 1× or smaller | [16 px](../../src/main/resources/assets/goshopping/textures/gui/brand_16.png) | Compact |
| 2× | [32 px](../../src/main/resources/assets/goshopping/textures/gui/brand_32.png) | Compact |
| 3× | [48 px](../../src/main/resources/assets/goshopping/textures/gui/brand_48.png) | Rendered directly from the compact vector at 3× |
| 4× | [64 px](../../src/main/resources/assets/goshopping/textures/gui/brand_64.png) | Standard |
| Higher scales and NeoForge mod list | [128 px](../../src/main/resources/assets/goshopping/textures/gui/brand_128.png) | Standard |

The approved [20 px](icon-20.png) and [24 px](icon-24.png) variants are retained for those exact display sizes. Neither is enlarged for the current header.

## Sources and credits

Original G1 Canopy artwork for Go Shopping. The editable [header](header.svg), [standard icon](icon.svg), [cover](cover.svg) and [social image](social.svg) are the approved vector masters. The release graphics use outlined Inter, JetBrains Mono and Noto Sans SC from Fenestra UI's SIL OFL 1.1 font collection. Credits belong to The Inter Project Authors, The JetBrains Mono Project Authors and Adobe respectively. The font licenses remain separate from the project's All Rights Reserved terms. No additional fonts are required.
