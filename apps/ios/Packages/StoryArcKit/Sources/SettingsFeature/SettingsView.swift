public import SwiftUI

public import Persistence
public import StoryArcCore

internal import DesignSystem

/// Settings, as the seven groups `settings-and-about` names.
///
/// The spec is specific about *why* they are groups: "so that a person can find one
/// without reading all of them", and each summary row "states its current value, so a
/// setting can be checked without entering the group". That second clause is why
/// ``SettingsGroup`` carries a summary at all — seven words would satisfy the first
/// clause and none of the second.
///
/// Two groups are deliberately thin. Sources belongs to the connectors and Downloads to
/// `offline-downloads`; neither exists yet, so both state what they will hold rather than
/// opening onto an empty screen. Saying "not yet" beats a blank page, and beats hiding
/// the group and leaving a reader to wonder where sources live.
public struct SettingsView: View {
    @Environment(\.theme) private var theme
    @Environment(\.dismiss) private var dismiss

    /// Held by the caller, not by this view.
    ///
    /// `settings-and-about` requires an appearance to apply "immediately across the whole
    /// app without a restart", and *immediately* means while the reader is still looking
    /// at the picker. A screen that owned its own copy and handed it back on the way out
    /// would satisfy "without a restart" and fail "immediately".
    @Binding private var settings: AppSettings

    /// Where the reading *defaults* live. A different store, for the reason 2.3 gives.
    private let readerStore: ReaderPreferences

    /// Returns everything this screen can set to its default, and nothing else.
    private let onReset: () -> Void

    /// The configured sources. Handed in, because the registry belongs to the library and a
    /// feature module never depends on another feature module.
    private let sources: [Source]
    private let itemCount: (Source.ID) -> Int
    private let isPartial: (Source.ID) -> Bool
    private let readCount: (Source.ID) -> Int?
    private let readTotal: (Source.ID) -> Int?
    private let onRemoveSource: (Source) -> Void
    private let onRenameSource: (Source, String) -> Void
    /// The five ways to add a source, moved here from the library toolbar (task 17.9).
    private let onAddFolder: () -> Void
    private let onImportSource: () -> Void
    private let onAddCatalogue: () -> Void
    private let onAddKavita: () -> Void
    private let onAddKomga: () -> Void
    private let onAddAudiobookshelf: () -> Void
    private let onAddShare: () -> Void
    /// Moves a source to the position a drag reports. `sources`: the order persists, and
    /// decides which of two sources holding one title the library shows.
    private let onReorderSource: (Source.ID, Int) -> Void

    /// Runs one of the five actions a source's detail screen offers. `sources` names all
    /// five; four of them had nowhere to be pressed.
    private let onSourceAction: (Source, SourceAction) async -> Void
    private let onSourceBrowse: (Source) -> Void

    /// What is on the device, and what it weighs. Handed in for the same reason the sources
    /// are: the downloads belong to the library that fetched them.
    private let downloads: DownloadLibrary
    private let bytesOnDisk: Int64

    /// What the imported copies weigh, out of ``bytesOnDisk``. Carried across for the same
    /// reason the total is: the copies belong to the library that made them, and a feature
    /// module never depends on another feature module.
    private let importedBytes: Int64

    /// Removes every download at once, which is what the Privacy screen's "clear
    /// downloads" means. The only download action left on this screen: removing one at a
    /// time belongs to the Downloads destination now, and clearing is not that in a loop —
    /// the host does it in one write, so a reader is never left with half a library gone.
    private let onClearDownloads: () -> Void

    /// The storage-full hold's own remedy: takes one finished download off the device,
    /// reversibly. See ``DownloadsSettings/onRemoveFinished``.
    private let onRemoveFinished: (Download) -> RemovedDownload?
    private let onRestoreFinished: (RemovedDownload) -> Void

    /// Export and import of the whole library, and what the app reloads after an import. Nil
    /// hides the two rows. `library-portability`.
    private let libraryTransfer: LibraryTransfer?
    private let onLibraryImported: (LibraryImportOutcome) -> Void
    /// Where the sync document lives, and when it syncs. Nil hides the section. `library-sync`.
    private let syncRunner: LibrarySyncRunner?

    /// What the summary rows state, so Sources and Downloads describe themselves.
    private var summary: LibrarySummary {
        LibrarySummary(sources: sources.count, bytesOnDisk: bytesOnDisk)
    }

    @State private var query = ""
    @State private var isConfirmingReset = false
    /// What the Reading row states. State, re-read on the way back from a group and after a
    /// reset: `readerStore` is not observable, so a read inside `body` kept the old value.
    @State private var readingDefaults: ShelfMemory

    /// Which group the screen has been pushed into, if any.
    ///
    /// A path rather than a self-contained `NavigationLink` per row: the home-screen menu
    /// offers Downloads directly, and a screen whose navigation lives entirely inside its
    /// own links is one nothing outside it can point at. Android's `SettingsScreen` holds
    /// the same value in the same place, for the same reason.
    @State private var path: [SettingMatch]

    public init(
        settings: Binding<AppSettings>,
        readerStore: ReaderPreferences,
        onReset: @escaping () -> Void,
        opensAtDownloads: Bool = false,
        sources: [Source] = [],
        itemCount: @escaping (Source.ID) -> Int = { _ in 0 },
        isPartial: @escaping (Source.ID) -> Bool = { _ in false },
        readCount: @escaping (Source.ID) -> Int? = { _ in nil },
        readTotal: @escaping (Source.ID) -> Int? = { _ in nil },
        onRemoveSource: @escaping (Source) -> Void = { _ in },
        onRenameSource: @escaping (Source, String) -> Void = { _, _ in },
        onAddFolder: @escaping () -> Void = {},
        onImportSource: @escaping () -> Void = {},
        onAddCatalogue: @escaping () -> Void = {},
        onAddKavita: @escaping () -> Void = {},
        onAddKomga: @escaping () -> Void = {},
        onAddAudiobookshelf: @escaping () -> Void = {},
        onAddShare: @escaping () -> Void = {},
        onReorderSource: @escaping (Source.ID, Int) -> Void = { _, _ in },
        onSourceAction: @escaping (Source, SourceAction) async -> Void = { _, _ in },
        onSourceBrowse: @escaping (Source) -> Void = { _ in },
        downloads: DownloadLibrary = DownloadLibrary(),
        bytesOnDisk: Int64 = 0,
        importedBytes: Int64 = 0,
        onClearDownloads: @escaping () -> Void = {},
        onRemoveFinished: @escaping (Download) -> RemovedDownload? = { _ in nil },
        onRestoreFinished: @escaping (RemovedDownload) -> Void = { _ in },
        libraryTransfer: LibraryTransfer? = nil,
        onLibraryImported: @escaping (LibraryImportOutcome) -> Void = { _ in },
        syncRunner: LibrarySyncRunner? = nil
    ) {
        _settings = settings
        self.readerStore = readerStore
        self.onReset = onReset
        _path = State(initialValue: opensAtDownloads ? [SettingMatch(group: .downloads)] : [])
        _readingDefaults = State(initialValue: readerStore.themes())
        self.sources = sources
        self.itemCount = itemCount
        self.isPartial = isPartial
        self.readCount = readCount
        self.readTotal = readTotal
        self.onRemoveSource = onRemoveSource
        self.onRenameSource = onRenameSource
        self.onAddFolder = onAddFolder
        self.onImportSource = onImportSource
        self.onAddCatalogue = onAddCatalogue
        self.onAddKavita = onAddKavita
        self.onAddKomga = onAddKomga
        self.onAddAudiobookshelf = onAddAudiobookshelf
        self.onAddShare = onAddShare
        self.onReorderSource = onReorderSource
        self.onSourceAction = onSourceAction
        self.onSourceBrowse = onSourceBrowse
        self.downloads = downloads
        self.bytesOnDisk = bytesOnDisk
        self.importedBytes = importedBytes
        self.onClearDownloads = onClearDownloads
        self.onRemoveFinished = onRemoveFinished
        self.onRestoreFinished = onRestoreFinished
        self.libraryTransfer = libraryTransfer
        self.onLibraryImported = onLibraryImported
        self.syncRunner = syncRunner
    }

    public var body: some View {
        NavigationStack(path: $path) {
            List {
                let matches = SettingsGroup.search(query)
                if matches.isEmpty {
                    Text("settings.search.empty \(query)", bundle: .module)
                        .foregroundStyle(theme.palette.textSecondary)
                }

                ForEach(matches) { match in
                    NavigationLink(value: match) {
                        Label {
                            VStack(alignment: .leading, spacing: StoryArcSpace.hair) {
                                Text(match.anchor?.titleKey ?? match.group.titleKey, bundle: .module)
                                // The group path, which is what makes a match
                                // actionable: a reader who searched "volume" needs to
                                // know it lives under Reading.
                                Text(
                                    match.anchor == nil
                                        ? match.group.summaryKey(
                                            for: settings, summary, readingDefaults: readingDefaults
                                        )
                                        : match.group.titleKey,
                                    bundle: .module
                                )
                                .textRole(.footnote)
                                .foregroundStyle(theme.palette.textSecondary)
                            }
                        } icon: {
                            Image(systemName: match.group.symbol)
                        }
                    }
                }

                if query.isEmpty {
                    Section {
                        Button(role: .destructive) { isConfirmingReset = true } label: {
                            Text("settings.reset", bundle: .module)
                        }
                    }
                }
            }
            .navigationDestination(for: SettingMatch.self) { match in
                detail(for: match.group, highlight: match.anchor)
                    .navigationTitle(Text(match.group.titleKey, bundle: .module))
            }
            .searchable(text: $query, prompt: Text("settings.search", bundle: .module))
            .onChange(of: path) { readingDefaults = readerStore.themes() }
            // `settings-and-about`: the app "confirms and states explicitly that sources,
            // downloads, and reading progress are not affected". Naming what survives is
            // the whole job — a confirmation that only says "are you sure" makes a reader
            // guess at the blast radius.
            .confirmationDialog(
                Text("settings.reset", bundle: .module),
                isPresented: $isConfirmingReset,
                titleVisibility: .visible
            ) {
                Button(role: .destructive) {
                    onReset()
                    readingDefaults = readerStore.themes()
                } label: {
                    Text("settings.reset.confirm", bundle: .module)
                }
            } message: {
                Text("settings.reset.body", bundle: .module)
            }
            // The measure, capped. `ui-revamp-2026-08.md:456` asks for it by name, and this
            // is the screen it was written about: a 13-inch iPad hands this list the whole
            // window, and a settings row whose label sits at the left margin and whose value
            // sits 1,300 points away is one a reader has to track across. The number is
            // ``StoryArcWindowClass/maxContentWidth``, the same one the sidebar's own
            // content, the home surface and the publication page already take — so the app
            // has one measure and not four.
            //
            // Centred, because a list pinned to the leading edge of a wide window with 600
            // points of nothing beside it reads as a layout that failed rather than one that
            // chose. Inert on a phone, which never reaches the cap, so this is one modifier
            // rather than a size-class branch.
            .frame(maxWidth: StoryArcWindowClass.maxContentWidth)
            .frame(maxWidth: .infinity)
            .navigationTitle(Text("settings.title", bundle: .module))
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button { dismiss() } label: { Text("settings.done", bundle: .module) }
                }
            }
        }
    }

    /// The screen behind a match, told which row the reader was pointed at.
    ///
    /// `highlight` travels all the way down rather than being resolved here, because the
    /// row is the only thing that knows where it is — a screen cannot tint what it does
    /// not lay out.
    @ViewBuilder
    private func detail(for group: SettingsGroup, highlight: SettingsAnchor? = nil) -> some View {
        switch group {
        case .appearance: AppearanceSettings(settings: $settings, highlight: highlight)
        case .reading:
            ReadingSettings(settings: $settings, readerStore: readerStore, highlight: highlight)
        case .privacy:
            PrivacySettings(
                settings: $settings,
                readerStore: readerStore,
                downloadedBytes: bytesOnDisk,
                onClearDownloads: onClearDownloads,
                hasSynchronizingSource: sources.contains { $0.kind == .kavitaServer || $0.kind == .komgaServer },
                highlight: highlight
            )
        case .about: AboutSettings()
        case .sources:
            SourcesSettings(
                sources: sources,
                itemCount: itemCount,
                isPartial: isPartial,
                readCount: readCount,
                readTotal: readTotal,
                onRemove: onRemoveSource,
                onRename: onRenameSource,
                onAddFolder: onAddFolder, onImportSource: onImportSource,
                onAddCatalogue: onAddCatalogue,
                onAddKavita: onAddKavita,
                onAddKomga: onAddKomga, onAddAudiobookshelf: onAddAudiobookshelf,
                onAddShare: onAddShare,
                downloads: downloads,
                perform: onSourceAction,
                onBrowse: onSourceBrowse,
                onReorder: onReorderSource,
                libraryTransfer: libraryTransfer,
                onLibraryImported: onLibraryImported,
                syncRunner: syncRunner,
                highlight: highlight
            )
        case .downloads:
            DownloadsSettings(
                bytesOnDisk: bytesOnDisk,
                importedBytes: importedBytes,
                downloads: downloads,
                settings: $settings,
                highlight: highlight,
                onRemoveFinished: onRemoveFinished,
                onRestoreFinished: onRestoreFinished
            )
        case .language:
            LanguageSettings(settings: $settings)
        }
    }
}
