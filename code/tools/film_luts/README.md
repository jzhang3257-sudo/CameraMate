# Film roll LUTs

`haldclut_to_lut.py` builds the film roll LUTs in `app/src/main/assets/film_luts/` from the RawTherapee Film
Simulation Collection. It reads the level-12 Hald CLUT PNGs straight from the collection's zip, resamples each to a
33³ lattice with trilinear interpolation and writes a 1089×33 PNG strip per roll (blue picks the 33-pixel slice, red
runs across it, green runs down). The `ROLLS` table in the script maps roll ids to source files.

Download https://rawtherapee.com/shared/HaldCLUT.zip (MD5 4742e362a70c1a1c0fb9042a17d285e1) outside the repository,
then run from `code/`:

```sh
python -I tools/film_luts/haldclut_to_lut.py /path/to/HaldCLUT.zip app/src/main/assets/film_luts
```

To compare candidate tables on a photo before choosing one:

```sh
python -I tools/film_luts/haldclut_to_lut.py /path/to/HaldCLUT.zip unused --preview photo.jpg sheet.png "HaldCLUT/Color/Fuji/Fuji Velvia 50.png" ...
```

The helper requires Pillow and NumPy. Never commit the zip or the full-size Hald CLUTs. The collection is CC BY-SA 4.0;
keep `app/src/main/assets/film_luts/LICENSE.md` and the THIRD_PARTY_NOTICES.md entry in step with `ROLLS`.
