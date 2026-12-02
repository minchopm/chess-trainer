# Third-party components

## Stockfish

This project includes Stockfish, a UCI chess engine.

- Copyright (C) 2004-2026 The Stockfish developers (see `ios/Vendor/Stockfish/AUTHORS`)
- Licensed under the **GNU General Public License version 3** — see `ios/Vendor/Stockfish/Copying.txt`
- Upstream: https://github.com/official-stockfish/Stockfish
- Version bundled: see `ios/Vendor/Stockfish/VERSION.txt`
- Modifications: none. The engine source is vendored unchanged. The only added
  file is `ios/Vendor/Stockfish/bridge/`, a C interface over its public `Engine`
  class, written for this project and licensed under GPLv3 along with the rest.

Because Stockfish is GPLv3 and is linked into the application, its terms bind
the whole application. Reckless adds the Affero requirement on top — see below —
so **this entire application is licensed under AGPLv3**, and `LICENSE` holds
that text. The complete corresponding source is at the repository this file
ships with.

### Neural networks

The two NNUE evaluation files are produced by the Stockfish project and
distributed under the same licence. They are not committed to this repository;
`ios/scripts/fetch-networks.sh` downloads the exact versions the bundled engine
expects.

## Reckless

This project includes Reckless, a second UCI chess engine, which the player can
choose in Settings instead of Stockfish.

- Copyright (C) the Reckless developers
- Licensed under the **GNU Affero General Public License version 3** — see
  `AGPL` (in the app: About → Read the Affero licence)
- Upstream: https://github.com/codedeliveryservice/Reckless
- Commit vendored: `789de8912672360030d2dae2263292fd37575ae3`
- Modifications: the engine source is vendored otherwise unchanged. The
  changes, all under `ios/Vendor/Reckless`:
  - `src/ffi.rs` — a new file, a C interface over the engine, written for this
    project. It exists because the crate exports nothing usable: every module in
    `src/lib.rs` is private, so no separate crate can reach the search. It also
    carries `rk_load_network`, which hands the engine its network from a file,
    and creating an engine fails cleanly when no network has been given.
  - `src/lib.rs` — one `pub mod ffi;`, declaring that file.
  - `src/nnue.rs` — the network can be loaded from a file at run time as well
    as compiled in: `load_network` and `has_network`, and a `OnceLock` that the
    evaluation reads from when a network was loaded.
  - `Cargo.toml` — `staticlib` added to `crate-type`, so it can be linked into
    an application; and a new feature, `embedded-network`, on by default, which
    decides whether the network is compiled in.
  - `build/build.rs` — the network is only looked for and downloaded when that
    feature is on.
  The app builds the engine with the feature off. Those additions are licensed
  under AGPLv3 along with the engine.

### Neural network

Reckless's NNUE evaluation file is produced by the Reckless project and
distributed under the same licence. It ships in the app as a file of its own,
`reckless.nnue`, and is loaded when the engine starts — it used to be compiled
into the engine, which made each platform's library 141 MB. It is not committed
to this repository; `ios/scripts/fetch-networks.sh` downloads the exact version
the engine expects, alongside Stockfish's two.

### What the AGPL means here

The GPL and the AGPL can be combined: **GPLv3 section 13** gives permission to
link a GPLv3 work with an AGPLv3 work, and says the AGPL's own section 13 then
applies to the combination.

That section requires anyone who lets users interact with the program *remotely
over a network* to offer those users its source. Brass Pawn does not: both
engines run on the device, and nobody interacts with a copy of this software
running somewhere else. Online play is two copies talking to each other through
Game Center, each one running on the phone of the person using it, which is not
what that clause is about — there is no instance of the program that a user
reaches across a network without having it. So the clause adds nothing in practice here
— but it travels with the application, and anyone who takes this source and puts
it behind a network service is bound by it.

Independently of that, the complete corresponding source is published, which is
what both licences require of a distributed application.

## Lichess databases

Most of the bundled tactics puzzles come from the Lichess puzzle database, and
the games behind Guess the Elo come from the Lichess game archives. Both are
released into the public domain under **CC0 1.0**.

- Source: https://database.lichess.org/
- No attribution is required by the licence; it is given here because it is
  deserved.
- The games keep the players' Lichess usernames out of the bundled file: the
  mode needs the ratings, not the people.

## GameKit

Online play uses Apple's Game Center. No game data leaves the two devices
playing: there is no server of ours in the middle, and nothing is collected.

## chess.js

Used only by the web version's build tooling, not by the iOS app.

- Copyright (c) Jeff Hlywa
- BSD 2-Clause licence

## Typefaces

Both are licensed under the SIL Open Font License 1.1, whose terms travel with
the files: `Resources/Fonts/OFL-cormorant.txt` and `OFL-jetbrains.txt` ship in
the app beside the fonts themselves.

- **Cormorant Garamond** — the display and body face. Copyright 2015 the
  Cormorant Project Authors, https://github.com/CatharsisFonts/Cormorant
- **JetBrains Mono** — the figures and anything set as data. Copyright 2020 the
  JetBrains Mono Project Authors, https://github.com/JetBrains/JetBrainsMono

Neither font is sold on its own or renamed, which is all the OFL asks of an
application that merely embeds them.

## The pieces and the board

Made for this app, from nothing: no ready-made set of pieces, board or texture
went into it.

- The **3D pieces** are built from measured coordinates in `Sources/BoardScene`,
  not imported from a model: the reference model consulted while shaping the
  knight is CC-BY-NC, which a paid app cannot use, so nothing of it is in the
  binary.
- The **carved sets** of the flat board — the piece images in
  `Resources/BoardAssets.xcassets/Pieces` — and the **maple and walnut
  squares** are renders of this project's own models, built in Blender.
- The **sounds** are synthesised, not recorded: a burst of noise for the contact
  and two decaying tones for the board under it.

## Android translations

Some short chess terms and interface labels are adapted from the Lichess
translation catalog. Copyright 2012–2026 the lila authors and translation
contributors. Licensed under the GNU Affero General Public License, version 3
or later. The full license ships alongside this notice in AGPL.txt.

Source: https://github.com/lichess-org/lila/tree/master/translation
Contributors: https://github.com/lichess-org/lila/graphs/contributors
