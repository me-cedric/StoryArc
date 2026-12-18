// swift-tools-version: 6.2
import PackageDescription

// One package, one dependency graph. Every feature is a target here rather than
// a separate package so the module boundaries stay visible in a single file.
let package = Package(
    name: "StoryArcKit",
    defaultLocalization: "en",
    platforms: [
        // ADR-0003: iOS 26 is the floor. macOS is carried so the pure-Swift
        // targets can be built and tested on the host without a simulator, and
        // because ADR-0004 puts a Mac target on this same codebase later.
        .iOS(.v26),
        .macOS(.v26),
    ],
    products: [
        .library(name: "DesignSystem", targets: ["DesignSystem"]),
        .library(name: "Formats", targets: ["Formats"]),
        .library(name: "Playback", targets: ["Playback"]),
        .library(name: "PlayerFeature", targets: ["PlayerFeature"]),
        .library(name: "StoryArcCore", targets: ["StoryArcCore"]),
        .library(name: "LibraryFeature", targets: ["LibraryFeature"]),
        .library(name: "ReaderFeature", targets: ["ReaderFeature"]),
        .library(name: "Persistence", targets: ["Persistence"]),
        .library(name: "SettingsFeature", targets: ["SettingsFeature"]),
        .library(name: "Catalogue", targets: ["Catalogue"]),
        .library(name: "Kavita", targets: ["Kavita"]),
        .library(name: "Komga", targets: ["Komga"]),
        .library(name: "Smb", targets: ["Smb"]),
        .library(name: "Kosync", targets: ["Kosync"]),
        .library(name: "Audiobookshelf", targets: ["Audiobookshelf"]),
    ],
    dependencies: [
        // The vendored libarchive RAR readers. A path dependency rather than a
        // copy inside this package: the same sources are compiled by the Android
        // build, and one copy is the only way that stays true.
        .package(path: "../../../../third_party/libarchive"),
        // The bundled typefaces and the licence inventory, both read by Android from
        // the same directories. One copy on disk is the only way that stays true.
        .package(path: "../../../../packages/licences"),
        // `network-share` needs SMB 2/3, which iOS has no API for. Pure Swift and
        // MIT, so no FFI boundary and no licence to argue about. ADR-0010.
        // Exact, not `from:`. A pre-1.0 package is free to change behaviour in a
        // patch release, and this one speaks a protocol to a server the reader
        // configured. The version moves in a reviewed diff or it does not move.
        // SMBClient 0.3.1, vendored with SMB 3 encryption added. ADR-0019.
        .package(path: "../../../../third_party/SMBClient"),
    ],
    targets: [
        .target(name: "DesignSystem", dependencies: ["StoryArcCore"]),
        .target(name: "StoryArcCore"),
        // ZIP, TAR, RAR headers and PDF are all ours or the platform's: ADR-0008
        // replaced ZIPFoundation with our own ranged-read ZIP reader, TAR and RAR
        // headers need no library, and PDF is PDFKit. libarchive is here for one
        // job only — decompressing a RAR entry, which is the one thing none of
        // the above can do.
        .target(
            name: "Formats",
            dependencies: [
                "StoryArcCore",
                // `AudiobookPart` and `Audiobook` live in `Playback` for the reason
                // `PublicationFormat` lives in `StoryArcCore`: the player draws parts,
                // seeks between them and names them, and none of that should require a ZIP
                // reader. This target produces them; it does not own them. The edge carries
                // value types only, and `Playback` depends on nothing here.
                "Playback",
                .product(name: "CLibarchive", package: "libarchive"),
            ]
        ),
        // The SMB seam. Everything above it works against `RandomAccessSource`
        // and learns nothing about the protocol. ADR-0010.
        // The catalogue is here because `SmbDiscovery` writes a sentence rather than a
        // condition: a refused local-network permission is explained by the module that
        // detects it, not by whichever screen happens to be showing.
        .target(
            name: "Smb",
            dependencies: [
                "Formats",
                "StoryArcCore",
                .product(name: "SMBClient", package: "SMBClient"),
            ],
            resources: [.process("Resources")]
        ),
        // `Playback` because the publication page draws an audiobook's chapters from the same
        // `PlaybackPart` list the player's own chapter list draws, so the two cannot disagree
        // about what a part is called or how long it runs. Declared rather than left to
        // SwiftPM's implicit module search, for the reason `Persistence` records below: an
        // undeclared transitive module resolves under `swift build` and fails under Xcode's
        // explicit-module build. No cycle — `Playback` depends on `StoryArcCore` and nothing
        // else, and `Formats` already depends on it.
        .target(
            name: "LibraryFeature",
            dependencies: [
                "DesignSystem", "StoryArcCore", "Formats", "Playback",
                "Persistence", "Catalogue", "Kavita", "Komga", "Smb", "Audiobookshelf",
            ],
            resources: [.process("Resources")]
        ),
        // One module per screen area, and no feature depends on another
        // (docs/architecture): the library opens the reader through the app layer.
        .target(
            name: "ReaderFeature",
            // `Playback`, not a feature: it is the same shared session layer `PlayerFeature`
            // and `StoryArcEpub`'s `EpubReaderFeature` already sit on, needed here so opening
            // a comic or a PDF can ask ``PlayerCentre/handover(opening:)`` and displace a
            // voice already speaking. D18.
            dependencies: ["DesignSystem", "StoryArcCore", "Formats", "Persistence", "Playback", "Kosync"],
            resources: [.process("Resources")]
        ),
        // The player's model, with no engine in it. Here rather than beside the
        // read-aloud session in `StoryArcEpub` because ADR-0005 keeps Readium behind that
        // package and this has to be visible to a narrated source that has never heard of
        // Readium — and because a session state machine asserted on the host is worth more
        // than one that needs a simulator.
        .target(
            name: "Playback",
            dependencies: ["StoryArcCore"],
            // AGENTS.md §7 asks every module for a `README.md`, and SwiftPM treats any file it
            // does not recognise inside a target as an undeclared resource — it warns, and a
            // warning nobody acts on is how the next one goes unread. Excluded rather than
            // processed: the module's documentation belongs in the repository, not in the app
            // bundle a reader downloads.
            exclude: ["README.md"],
            // One string, and it has to be one answer: an unnamed part is called "Part 3"
            // on the compact bar and on the lock screen, and `audio-playback` requires
            // those two to match. A model target carrying a catalogue is unusual here, and
            // that requirement is why.
            resources: [.process("Resources")]
        ),
        // The player's surfaces. Apart from `Playback` because that target must stay
        // free of SwiftUI and DesignSystem: `Formats` depends on it for `AudiobookPart`,
        // and a parser has no business linking a design system.
        .target(
            name: "PlayerFeature",
            dependencies: ["DesignSystem", "Playback", "StoryArcCore"],
            // See `Playback`'s own exclusion above.
            exclude: ["README.md"],
            resources: [.process("Resources")]
        ),
        // ADR-0006 names SwiftData here and Room on Android. The schema semantics
        // are shared; the implementations are not.
        .target(name: "Catalogue", dependencies: ["StoryArcCore"]),
        .target(name: "Kavita", dependencies: ["StoryArcCore", "Catalogue"]),
        // The Komga REST client. Shares no code with `Kavita`: the servers share no route or type.
        .target(name: "Komga", dependencies: ["StoryArcCore", "Catalogue"]),
        // KOReader sync server. `Persistence` only for `CredentialStore`, which holds the key.
        .target(name: "Kosync", dependencies: ["StoryArcCore", "Persistence", "Catalogue"]),
        // Audiobookshelf server. `Persistence` only for `CredentialStore`, which holds the token.
        .target(name: "Audiobookshelf", dependencies: ["StoryArcCore", "Persistence", "Catalogue"]),
        // Depends on `Kavita` for one reason: `KavitaOrigin` lives here, and turning a
        // reflowable position into the page number Kavita's `progress` route wants is
        // `KavitaExchange.pageNumber`'s job, not a second copy of its arithmetic.
        .target(name: "Persistence", dependencies: ["StoryArcCore", "Kavita", "Komga"]),
        .target(
            name: "SettingsFeature",
            dependencies: [
                "DesignSystem", "StoryArcCore", "Persistence", "Kosync", "Catalogue",
                .product(name: "StoryArcLicences", package: "licences"),
            ],
            resources: [.process("Resources")]
        ),
        .testTarget(
            name: "SmbTests",
            // The vendored client too, so its SMB 3 ciphers and dialects are tested directly.
            dependencies: ["Smb", "StoryArcCore", .product(name: "SMBClient", package: "SMBClient")]
        ),
        .testTarget(name: "DesignSystemTests", dependencies: ["DesignSystem"]),
        .testTarget(
            name: "StoryArcCoreTests",
            dependencies: ["StoryArcCore"],
            // Read through #filePath by `SyncDocumentFixture` and by Android's tests.
            exclude: ["sync-written-by-ios.json"]
        ),
        .testTarget(name: "FormatsTests", dependencies: ["Formats"]),
        .testTarget(name: "PlaybackTests", dependencies: ["Playback", "StoryArcCore"]),
        // `StoryArcCore` is explicit rather than left to transitive visibility:
        // `PlayerLabelsTests` moves the interface language, because the spoken position is
        // the one player label a screen reader reads in the reader's own words.
        .testTarget(name: "PlayerFeatureTests", dependencies: ["PlayerFeature", "StoryArcCore"]),
        .testTarget(name: "PersistenceTests", dependencies: ["Persistence"]),
        .testTarget(name: "CatalogueTests", dependencies: ["Catalogue"]),
        .testTarget(name: "KavitaTests", dependencies: ["Kavita", "Catalogue"]),
        .testTarget(name: "KomgaTests", dependencies: ["Komga", "Catalogue", "StoryArcCore"]),
        .testTarget(name: "KosyncTests", dependencies: ["Kosync", "StoryArcCore", "Persistence", "Catalogue"]),
        .testTarget(
            name: "AudiobookshelfTests",
            dependencies: ["Audiobookshelf", "StoryArcCore", "Persistence", "Catalogue"]
        ),
        // `Playback`, for `ReaderVoiceHandoverTests`: D18 needs a `PlaybackSource` double and
        // a `PlayerCentre` of the suite's own to assert the comic and PDF reader's handover.
        .testTarget(name: "ReaderFeatureTests", dependencies: ["ReaderFeature", "Playback", "StoryArcCore"]),
        // `Persistence` is explicit rather than left to transitive visibility:
        // `SourceProgressNoteTests` names `ImportedCopies.sourceID`, which is the source the
        // detail screen has to *not* say "kept on this device only" about.
        .testTarget(
            name: "SettingsFeatureTests",
            dependencies: ["SettingsFeature", "Persistence", "StoryArcCore", "Kosync"]
        ),
        // The adaptive layout decides what a sidebar holds, and there is no simulator in
        // this repository's loop. What can be asserted without one is asserted here.
        // `Catalogue` and `Kavita` are here because what the library does with an address
        // — which of the two a pasted URL is — is asserted against both parsers.
        // `Smb` is explicit rather than left to transitive visibility: `SmbSheetAdviceTests`
        // puts a `SmbDiscovery` into the state a refused local-network permission leaves it
        // in, and the method that does so is internal to that module.
        // `Playback` is explicit rather than left to transitive visibility:
        // `DetailChaptersTests` builds the `PlaybackPart` list the publication page draws its
        // chapters from, which is the same model the player's own chapter list draws.
        .testTarget(
            name: "LibraryFeatureTests",
            dependencies: [
                "LibraryFeature", "Catalogue", "Formats", "Kavita", "Persistence",
                "Playback", "StoryArcCore", "Smb", "Komga", "Audiobookshelf",
            ]
        ),
    ]
)

for target in package.targets {
    target.swiftSettings = (target.swiftSettings ?? []) + [
        .swiftLanguageMode(.v6),
        .enableUpcomingFeature("ExistentialAny"),
        .enableUpcomingFeature("InternalImportsByDefault"),
    ]
}
