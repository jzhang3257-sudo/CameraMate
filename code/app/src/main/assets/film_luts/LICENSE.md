# Film roll LUTs

The `.png` files in this folder are colour look-up tables for CameraMate's film rolls. They are adapted from the
**RawTherapee Film Simulation Collection**, version 2015-09-20, by Pat David, Pavlov Dmitry and Michael Ezra.

- Source: https://rawtherapee.com/shared/HaldCLUT.zip (MD5 4742e362a70c1a1c0fb9042a17d285e1)
- License: Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0),
  https://creativecommons.org/licenses/by-sa/4.0/
- Changes: each level-12 Hald CLUT (144³ entries) was resampled with trilinear interpolation to a 33³ lattice and
  stored as a 1089×33 PNG strip by `code/tools/film_luts/haldclut_to_lut.py`. No other changes were made.
- These adapted files are shared under CC BY-SA 4.0 as well. The CameraMate code that reads them keeps its own license.

| File | Roll in the app | Source Hald CLUT |
|---|---|---|
| warm_400.png | Warm 400 | Color/Kodak/Kodak Portra 400 2.png |
| vivid_slide_50.png | Vivid Slide 50 | Color/Fuji/Fuji Velvia 50.png |
| cool_chrome_100.png | Cool Chrome 100 | Color/Fuji/Fuji Provia 100F.png |
| faded_instant.png | Faded Instant | Color/Polaroid/Polaroid 669 3.png |
| classic_bw_400.png | Classic B&W 400 | Black-and-White/Kodak/Kodak TRI-X 400 2.png |
| hard_bw_3200.png | Hard B&W 3200 | Black-and-White/Ilford/Ilford Delta 3200 3 +.png |

Cinema 500T has no file here; its look is built in code.

Trademark disclaimer from the collection: the trademarked film names above only say which film stock each table is
designed to approximate. Neither the collection's publisher and authors nor CameraMate are affiliated with or
endorsed by the companies that own the trademarks.
