# Third-party notices

## Offline training library

[Exercise data by RepDB (repdb.co)](https://repdb.co) © 2026 Sergei Argutin.
The build uses 708 illustrated exercises from the
[RepDB free tier](https://github.com/RepDB/exercise-dataset/tree/240f80216db18050f19d9cd8402ca126476d2b96)
under its [Free Tier License v1.0](https://github.com/RepDB/exercise-dataset/blob/240f80216db18050f19d9cd8402ca126476d2b96/LICENSE-DATA.md).
The app alternates start and peak illustrations for 523 exercises and shows
one pose for 185. Paid preview animations are excluded. RepDB assets are
for in-app use with attribution. Do not redistribute them as a dataset or
use them as generative AI inputs.

[Workout Free Videos](https://github.com/namnq/workout-free-videos/tree/723c84faac2cb6e09c3d3efda4e2b64753c3bd29)
provides 127 video clips and Chinese cues under
[CC0 1.0](https://github.com/namnq/workout-free-videos/blob/723c84faac2cb6e09c3d3efda4e2b64753c3bd29/LICENSE).
79 clips accompany RepDB exercises. The other 48 have separate entries
with stills taken from the clips. Localized names, movement cues and
programming rules are maintained separately from the legacy review ledger.

The Android build retrieves both pinned archives, verifies their content
and caches them under build/catalog-cache. Packaging requires Pillow and
ffmpeg. The APK includes both license texts in res/raw/catalog_credits.txt.

## Legacy exercises dataset

This app bundles a normalized Chinese text snapshot of
[`hasaneyldrm/exercises-dataset`](https://github.com/hasaneyldrm/exercises-dataset)
at commit `7455efae41b330c265e7cd4b78dfa848e7ce5ebd`.

Included fields: exercise identifiers and names, body categories, equipment,
target and secondary muscle metadata, and Chinese instruction steps. These
code/data portions are provided under the MIT License. The complete upstream
license is packaged at `app/src/main/assets/licenses/exercises-dataset-LICENSE.txt`.

The upstream images and GIFs are copyrighted by Gym visual and are explicitly
excluded from this app because cloning the repository does not grant a reuse
license for that media.

## Archived candidate pose gallery

The source-only gallery under `app/src/main/assets/motion_candidates/`
is excluded from the APK. These images carry no training approval. Its
[index](app/src/main/assets/motion_candidates/index.json) records the source
URL, original and bundled SHA-256, license and local identifier for each item.
SVG poses were rendered at 480 × 480 on transparent canvases. Loops show
discrete images with no generated intermediate poses.

- **Workout Guide** © 2026 Bryl Lim. [Bodyweight Squat](https://github.com/bryllim/workout-guide/tree/aac599224bb9780305239607ef98540b7e0ce389/packages/workout-guide/assets/bodyweight-squat)
  and [Jumping Jack](https://github.com/bryllim/workout-guide/tree/aac599224bb9780305239607ef98540b7e0ce389/packages/workout-guide/assets/jumping-jack)
  each use three SVG poses, rendered to PNG and presented in reverse file order.
  The source and these adapted images are licensed under
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
  See the [asset license](https://github.com/bryllim/workout-guide/blob/aac599224bb9780305239607ef98540b7e0ce389/LICENSE-ASSETS)
  and [original attribution](https://github.com/bryllim/workout-guide/blob/aac599224bb9780305239607ef98540b7e0ce389/ATTRIBUTION.md).
- **wger**. [Kettlebell deadlifts](https://wger.de/media/exercise-images/1003/772d6e47-3865-4944-9255-7435d0b06782.png),
  [image record 685](https://wger.de/api/v2/exerciseimage/685/),
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
  The API identifies the image as AI-generated and lists no individual author.
  Original PNG unchanged, both positions in one frame.
- **Flow Exercise Dataset**. [Source artwork](https://github.com/ozansozuozgit/flow-exercise-dataset/tree/961bb2739015da373daa43b960c28ee839fe93e6/assets)
  for IDs 0289, 0336, 0381, 0413, 0417, 0493, 0805, 0809 and 1459.
  [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) applies to
  the rights Flow can dedicate. The preview silhouettes were produced using
  generative tools. Original prompting and provenance records are incomplete.
  See the [artwork terms](https://github.com/ozansozuozgit/flow-exercise-dataset/blob/961bb2739015da373daa43b960c28ee839fe93e6/ARTWORK-LICENSE)
  and [source limitations](https://github.com/ozansozuozgit/flow-exercise-dataset/blob/961bb2739015da373daa43b960c28ee839fe93e6/NOTICE.md).
  Only the illustrations are used. The app retains its own equipment and
  exercise definitions.

## Historical Free Exercise DB mapping

The original importer matched 113 English names against
[`yuhonas/free-exercise-db`](https://github.com/yuhonas/free-exercise-db)
at commit `b0eed061e1c832b3ed815fbaa4b45b3cdc14df49`.
Its JSON uses the Unlicense. The [upstream image notice](https://github.com/yuhonas/free-exercise-db#license--attribution)
warns that the same assumption cannot be made for photographs. Do not infer
permission to redistribute photographs from the JSON license or from an old
name match. The old mapping and import-time counts do not identify the
current pixels. For legacy exercises the APK bundles the fingerprinted exercise
illustrations selected from the review ledger. The complete source directory
is retained for local review and should not be distributed as a media pack.
