internal import SwiftUI

internal import Catalogue
internal import DesignSystem
internal import Formats
internal import StoryArcCore

/// What a catalogue says about one publication, and every way it offers to get it.
///
/// `opds-catalog`: the app "selects EPUB for reflowable reading and lets the user choose
/// another format from the publication detail screen". This is that screen. Until it
/// existed the choice lived in a long-press menu — a place a reader has to already know
/// about, offering a decision with none of the context needed to make it.
///
/// The art leads, per the project's rule that the artwork is the interface: the cover at a
/// size worth looking at, and the metadata under it in the order a reader asks for it.
struct CatalogueDetailView: View {
    @Environment(\.theme) private var theme
    @Environment(\.displayScale) private var displayScale

    let entry: OpdsEntry
    let credential: OpdsCredential?

    /// The page's client, so the cover comes down behind the same credential the feed did.
    let client: OpdsClient

    let queue: DownloadQueue
    let sourceID: UUID
    let onOpen: (Publication, URL) -> Void

    @State private var cover: Image?

    /// The download the reader is being asked to spend mobile data on, if one is.
    @State private var meteredAsk: MeteredAsk?
    @State private var confirmingRemoval = false

    var body: some View {
        let onDevice = queue.onDevice.contains(queue.downloadID(for: entry.id, sourceID: sourceID))
        let active = queue.library.pending

        return ScrollView {
            VStack(alignment: .leading, spacing: StoryArcSpace.lg) {
                artwork

                CatalogueDetailHeadline(entry: entry, isDownloaded: onDevice)

                CatalogueFormatChoice(
                    entry: entry,
                    isDownloaded: onDevice,
                    onTake: { link in Task { await take(using: link) } },
                    onRead: { Task { await read() } },
                    onRemove: { confirmingRemoval = true },
                    onStream: readStreamed
                )

                if let summary = entry.summary, !summary.isEmpty {
                    Text(summary)
                        .textRole(.body)
                        .foregroundStyle(theme.palette.textSecondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }

                if let updated = entry.updated {
                    Text(
                        "catalogue.detail.updated \(updated.formatted(abbreviatedDateStyle))",
                        bundle: .module
                    )
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textTertiary)
                }
            }
            .padding(StoryArcSpace.gutter)
        }
        .background(theme.palette.surfaceCanvas)
        .safeAreaInset(edge: .bottom) {
            if let first = active.first {
                DownloadBanner(
                    download: first,
                    others: active.count - 1,
                    onCancel: { queue.cancel(first.id) },
                    onResume: { queue.resume(first.id) }
                )
            }
        }
        .meteredConfirmation($meteredAsk) { asked in
            Task { await take(using: asked.acquisition, overridingMeteredConnection: true) }
        }
        .removeDownloadConfirmation($confirmingRemoval) {
            queue.remove(queue.downloadID(for: entry.id, sourceID: sourceID))
        }
        .navigationTitle(entry.title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .task { await loadCover() }
    }

    /// The cover, large, with the title standing in for one that never arrives.
    ///
    /// Capped rather than full-bleed: a 2:3 cover across an iPad is a cover nobody can see
    /// the whole of without scrolling, and the metadata under it is the point of the screen.
    @ViewBuilder
    private var artwork: some View {
        HStack {
            Spacer(minLength: 0)

            Group {
                if let cover {
                    cover.resizable().scaledToFill()
                } else {
                    ZStack {
                        theme.palette.surfaceRaised
                        Text(entry.title)
                            .textRole(.headline)
                            .foregroundStyle(theme.palette.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(StoryArcSpace.md)
                    }
                }
            }
            .frame(maxWidth: StoryArcSpace.huge * 4)
            .aspectRatio(2 / 3, contentMode: .fit)
            .clipShape(.rect(cornerRadius: StoryArcRadius.lg))
            .overlay(
                RoundedRectangle(cornerRadius: StoryArcRadius.lg)
                    .stroke(theme.palette.borderSubtle, lineWidth: 1)
            )
            // Decorative: the title is read out of the headline below, and a screen reader
            // announcing it twice reads as a stutter.
            .accessibilityHidden(true)

            Spacer(minLength: 0)
        }
    }

    /// Takes the format the app would have picked. The button a reader presses without
    /// thinking about formats at all.
    private func read() async {
        guard let best = CatalogueAcquisition.best(of: entry) else { return }
        await take(using: best)
    }

    /// Opens the comic page by page from the catalogue's OPDS-PSE stream. Nothing is queued
    /// and nothing is written to disk; the identity is the stream's own address.
    private func readStreamed() {
        guard let stream = entry.pageStream, let address = PageStreamAddress.make(stream) else { return }
        onOpen(
            Publication(
                identity: PublicationIdentity(normalizedPath: address.absoluteString),
                format: .cbz,
                displayTitle: entry.title,
                series: entry.series,
                authors: entry.authors,
                summary: entry.summary,
                origin: .inferred,
                pageCount: stream.count
            ),
            address
        )
    }

    /// Fetches one acquisition and hands what came back to the reader.
    ///
    /// An already-downloaded publication opens from disk whichever row was pressed:
    /// `offline-downloads` does not re-fetch what is here, and the queue is the authority on
    /// what that is.
    /// - Parameter overridingMeteredConnection: the reader has already been asked and
    ///   agreed. Only ever `true` on the way back from ``meteredConfirmation(_:onConfirm:)``,
    ///   which is what keeps the grant to the one publication it was given for.
    private func take(
        using link: OpdsAcquisition,
        overridingMeteredConnection: Bool = false
    ) async {
        if let file = queue.downloaded(entry, sourceID: sourceID) {
            await open(from: file)
            return
        }
        // `offline-downloads`' *Overriding once*. Pressing a format on a metered link is
        // the "explicitly downloads a specific publication" the scenario describes, so the
        // reader is asked, with the size, before their allowance is spent — and the fetch
        // resumes from the dialog rather than from here.
        if !overridingMeteredConnection, queue.needsMeteredConfirmation(entry, sourceID: sourceID) {
            meteredAsk = MeteredAsk(
                entry: entry,
                acquisition: link,
                bytes: queue.statedBytes(of: entry, sourceID: sourceID)
            )
            return
        }
        if await openStreamed(link, overridingMeteredConnection: overridingMeteredConnection) {
            return
        }
        guard let file = await queue.fetch(
            entry,
            using: link,
            sourceID: sourceID,
            overridingMeteredConnection: overridingMeteredConnection
        ) else { return }
        await open(from: file)
    }

    /// Enqueues and opens straight from the acquisition address, for a format whose decoder
    /// can read from a source rather than a file.
    ///
    /// `offline-downloads`' *Reading while downloading*: the rule ``PublicationDetailView``
    /// already applies through ``ReadingAddress``, asked here before anything has a local
    /// file to open at all. Leaves the blocking fetch in ``take(using:overridingMeteredConnection:)``
    /// to run — by returning `false` — for a format that needs a file, or when the stream
    /// cannot be opened.
    private func openStreamed(
        _ link: OpdsAcquisition,
        overridingMeteredConnection: Bool
    ) async -> Bool {
        guard ShareOpening.catalogueReadsWhereItLies(PublicationFormat(mediaType: link.mediaType))
        else { return false }
        queue.enqueue(
            entry,
            using: link,
            sourceID: sourceID,
            overridingMeteredConnection: overridingMeteredConnection
        )
        let id = queue.downloadID(for: entry.id, sourceID: sourceID)
        guard let address = ReadingAddress.of(
            local: nil, transfer: queue.library[id], readsWhereItLies: true
        ) else { return false }
        guard let source = try? await ComicArchiveOpener.source(for: address),
              let publication = try? await PublicationIndexer.index(
                  source: source,
                  name: address.lastPathComponent,
                  identity: PublicationIdentity(normalizedPath: address.absoluteString),
                  seriesHint: entry.series
              )
        else { return false }
        onOpen(publication, address)
        return true
    }

    private func open(from file: URL) async {
        guard let publication = try? await PublicationIndexer.index(
            fileAt: file,
            catalogueSeries: entry.series
        ) else { return }
        onOpen(publication, file)
    }

    /// The full-size cover, not the thumbnail the grid settled for.
    private func loadCover() async {
        guard cover == nil, let url = entry.cover ?? entry.thumbnail else { return }
        guard let data = try? await client.data(at: url, credential: credential) else { return }
        // The artwork is capped at `huge * 4` wide, so a 2:3 cover is `huge * 6` tall.
        cover = await RemoteCover.image(from: data, maxPixelSize: Int(StoryArcSpace.huge * 6 * displayScale))
    }
}

/// Title, authors, series — the publication's own metadata, as the feed reports it.
struct CatalogueDetailHeadline: View {
    @Environment(\.theme) private var theme

    let entry: OpdsEntry
    let isDownloaded: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.xs) {
            if isDownloaded {
                Label {
                    Text("catalogue.entry.downloaded", bundle: .module)
                } icon: {
                    Image(systemName: "arrow.down.circle.fill")
                }
                .textRole(.caption)
                .foregroundStyle(StoryArcColor.Status.success)
            }

            Text(entry.title)
                .textRole(.title2)
                .foregroundStyle(theme.palette.textPrimary)

            if !entry.authors.isEmpty {
                Text(localizedJoin(entry.authors))
                    .textRole(.subheadline)
                    .foregroundStyle(theme.palette.textSecondary)
            }

            // Written rather than localised: a series name and a number joined by a hash is
            // the same in every language this app speaks, and a two-argument catalogue key
            // is one SwiftUI cannot look up.
            //
            // Composed by ``seriesLine(for:)``, which also decides whether it is worth
            // drawing. This headline used to compose it unconditionally, so an entry titled
            // `Harbour Lights #1` set the title in `title2` and repeated it in `footnote`
            // three lines down — the same defect the grid cell above it had.
            if let series = seriesLine(for: entry) {
                Text(series)
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textTertiary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension View {
    /// Removing a download deletes its file, and nothing here can bring it back.
    func removeDownloadConfirmation(_ isPresented: Binding<Bool>, onConfirm: @escaping () -> Void) -> some View {
        confirmationDialog(
            Text("catalogue.remove.confirm", bundle: .module),
            isPresented: isPresented,
            titleVisibility: .visible
        ) {
            Button(role: .destructive, action: onConfirm) {
                Text("downloads.remove", bundle: .module)
            }
        }
    }
}
