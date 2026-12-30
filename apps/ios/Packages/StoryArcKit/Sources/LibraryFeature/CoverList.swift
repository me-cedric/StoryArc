public import SwiftUI

internal import DesignSystem
public import StoryArcCore

/// The compact list.
///
/// `library-browsing` requires a list beside the grid: past a certain size a
/// library is scanned by title rather than recognised by artwork, and a screen of
/// covers holds nine rows where a list holds twenty.
///
/// The same cells' worth of information, laid out for reading rather than for
/// looking: a small cover, the title, what distinguishes it, and how far in the
/// reader got.
struct CoverList: View {
    @Environment(\.theme) private var theme
    @Environment(\.displayScale) private var displayScale

    let publications: [Publication]
    /// Search results under their own headings. Empty means there is no search running and
    /// the list is one run of rows.
    var groups: [MatchGroup] = []
    /// How a long shelf divides, or empty when it is short enough to scan.
    ///
    /// `library-browsing`'s *Sectioning a long library* says "the library", so it binds this
    /// layout as much as the grid — and this parameter is what it used to lack. The divide is
    /// asked for one column here, ``LibrarySections/divide(_:by:columns:locale:)``, because a
    /// heading over a single column costs one row and leaves no part-empty row behind it.
    ///
    /// Drawn as `List`'s own sections rather than through ``SectionedShelf``, which is the
    /// smaller of the two ways to do this. `SectionedShelf` exists because a pinned header
    /// has to share one lazy stack with the cells it heads, and that is a grid problem: a
    /// plain `List` pins a section header by itself. This file already drew headed sections
    /// for the search groups, so the divided shelf is those same lines reading a different
    /// source of titles, and the list keeps one header style for both things it heads.
    var sections: [LibrarySection] = []
    let model: LibraryModel

    // No `onOpen`. A row is a cover drawn small, and `publication-detail` sends every cover
    // to the publication's page; ``ListRow`` pushes the route itself.

    /// What the reader has picked, or `nil` when they are not picking.
    ///
    /// `collections-and-reading-lists` asks for bulk selection from the library, and the
    /// library is whichever of these two layouts the reader chose. Selecting in one and not
    /// the other would make the layout toggle a feature switch.
    var selection: Set<String>?
    var onToggle: (Publication) -> Void = { _ in }

    /// The rows that stand for a series, by the id of the publication standing for them.
    ///
    /// The same dictionary ``CoverGrid`` takes, and it is here because the list used to take
    /// nothing: a row standing for *Superman Batman* opened issue #1 and the other nineteen
    /// were unreachable in this layout. `library-browsing`'s *Opening a series* scenario
    /// already required the series to open, and one of the two layouts could not.
    var seriesRows: [String: LibraryRow] = [:]

    private let thumbnailWidth: CGFloat = 44

    var body: some View {
        List {
            // `library-browsing`: results are "grouped by match kind" while a search is
            // running. A list already has section headers, so grouping here costs the
            // reader nothing to learn.
            if !groups.isEmpty {
                ForEach(groups) { group in
                    Section {
                        ForEach(group.publications) { row($0) }
                    } header: {
                        Text(group.kind.titleKey, bundle: .module)
                    }
                }
            } else if !sections.isEmpty {
                // The search wins the headings when both could have them, and the caller
                // agrees: it divides nothing while a search is running, because two sets of
                // headings across one another are two answers to one question.
                //
                // The rows keep `Publication.id` as their identity inside the sections, and
                // the index down the shelf's side jumps by that id. So a letter still lands
                // on the first row filed under it — `LibraryRailTests` holds that.
                ForEach(sections) { section in
                    Section {
                        ForEach(section.publications) { row($0) }
                    } header: {
                        // The identifier the index scrolls to, for the reason
                        // ``LibraryRail/anchors(sections:)`` gives: a pinned heading covers a
                        // row anchored at the top of the scroll view.
                        Text(section.title).id(section.id)
                    }
                }
            } else {
                ForEach(publications) { row($0) }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    private func row(_ publication: Publication) -> some View {
        ListRow(
            publication: publication,
            model: model,
            thumbnailWidth: thumbnailWidth,
            maxPixelSize: Int(thumbnailWidth * displayScale),
            isPicked: selection?.contains(publication.id),
            onToggle: onToggle,
            // ``CoverGrid`` composes this pair the same way, so the two layouts cannot
            // answer "what does this row stand for" differently again.
            series: seriesRows[publication.id].flatMap { row in
                guard case let .series(name, members) = row else { return nil }
                return (name: name, count: members.count)
            }
        )
        .listRowBackground(theme.palette.surfaceCanvas)
    }
}

struct ListRow: View {
    @Environment(\.theme) private var theme
    /// Set by the Library split's shelf column, where a value link finds no destination.
    @Environment(\.openPublicationRoute) private var openRoute
    @Environment(\.openSeriesRoute) private var openSeries
    /// A source coming back should not make a thumbnail flick to full brightness — but a
    /// reader who asked for less motion gets the change with no crossfade at all.
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// At the accessibility sizes a title wraps instead of ending in an ellipsis after a word.
    @Environment(\.dynamicTypeSize) private var textSize

    let publication: Publication
    let model: LibraryModel
    let thumbnailWidth: CGFloat
    let maxPixelSize: Int

    /// Whether this one is picked, or `nil` when the library is not in selection mode.
    var isPicked: Bool?
    var onToggle: (Publication) -> Void = { _ in }
    /// The series this row stands for, when it stands for one.
    ///
    /// ``CoverCell/series`` carries the identical pair for the identical reason: a row that
    /// stands for a series is captioned with the count and leads to the series, not to
    /// whichever issue happens to lead it.
    var series: (name: String, count: Int)?

    @State private var cover: CGImage?

    /// The server whose list just refused this publication, if one did.
    @State private var refusedServer: String?

    /// The publication whose progress is about to be cleared, once the reader confirms.
    @State private var restarting: Publication?

    /// The row, and what a tap on it does.
    ///
    /// A link to the publication's page, for ``CoverCell``'s reason: the grid losing the old
    /// behaviour while the list kept it would make "what does a tap do" depend on a layout
    /// toggle. While the reader is picking, a tap still picks.
    ///
    /// A publication nothing can open **is** tappable now, matching the grid and matching
    /// Android — see ``CoverCell`` for the argument. The page is where a refusal is
    /// explained, and a row that leads nowhere explains nothing.
    ///
    /// A link inside a `List` draws the system's disclosure indicator, and it is kept rather
    /// than fought. There is no public way to suppress it short of going back to a `Button`
    /// and navigating by hand, and the chevron is now *true*: the row leads somewhere the
    /// reader can come back from. It was absent before because the row opened a full-screen
    /// reader, which is the one place a chevron would have been a lie.
    var body: some View {
        Group {
            if isPicked == nil {
                if let series, let openSeries {
                    // A series takes the same road the grid gives it. Falling through to the
                    // publication branch is what left this layout opening the issue leading
                    // the series — see ``CoverCell``, which made the same correction.
                    Button { openSeries(SeriesRoute(name: series.name)) } label: { line }
                        .buttonStyle(.plain)
                } else if let openRoute {
                    // Inside the Library split — see ``OpenPublicationRoute``. The system's
                    // disclosure chevron goes with the link; the row still leads to the page.
                    Button { openRoute(PublicationRoute(publication)) } label: { line }
                        .buttonStyle(.plain)
                } else if let series {
                    NavigationLink(value: SeriesRoute(name: series.name)) { line }
                        .buttonStyle(.plain)
                } else {
                    NavigationLink(value: PublicationRoute(publication)) { line }
                        .buttonStyle(.plain)
                }
            } else {
                line
                    .contentShape(.rect)
                    .onTapGesture { if isPicked != nil { onToggle(publication) } }
            }
        }
        // The same long press the grid answers. `native-experience` asks for the system's
        // context menu wherever the app needs one, and a publication does not stop having
        // shelves because the reader switched to the list layout — until this was here,
        // marking something read was a thing you could only do in the grid, which is a rule
        // no reader could have guessed.
        //
        // Absent while picking, for the reason the grid's is: the bar below is already
        // offering the same actions for everything that is picked.
        .contextMenu {
            if isPicked == nil {
                // Every argument named. A trailing closure here bound to `onRefused` —
                // the first parameter with no default — and left `onRestart` on its own,
                // so *Start from the beginning* drew and did nothing. `onRestart` is
                // optional now and the menu declines to draw a button it cannot deliver,
                // but the call reads as what it means either way.
                PublicationActionMenu(
                    model: model,
                    publication: publication,
                    onRefused: { server, _ in refusedServer = server },
                    onRestart: { restarting = publication }
                )
            }
        } preview: {
            if isPicked == nil {
                PublicationPreviewCard(publication: publication, model: model)
            }
        }
        // `reading-progress` asks for the action "from the publication's own cover in the
        // library", and the list is the shelf drawn as rows. The confirmation is the same
        // one the grid presents, from the same modifier, so the two cannot drift.
        .restartConfirmation($restarting, model: model)
        .refusedByServer($refusedServer, model: model, publication: publication)
        .accessibilityElement(children: .combine)
        // Spelled out rather than left to `.combine`. The row draws two facts a screen
        // reader cannot see — a mark in the corner of a thumbnail and an opacity — and
        // combining children announces only what is written on screen. It is the grid's own
        // composition, from the grid's own rule, so a reader who switches layouts hears the
        // same sentence about the same book.
        .accessibilityLabel(accessibilityLabel)
        .accessibilityAddTraits(publication.isOpenable ? .isButton : [])
        .accessibilityAddTraits(isPicked == true ? .isSelected : [])
        .task(id: model.coverLoadKey(for: publication)) {
            cover = await model.cover(for: publication, maxPixelSize: maxPixelSize)
        }
    }

    /// The thumbnail, the title, what tells it from its neighbours, and how far in.
    private var line: some View {
        HStack(spacing: StoryArcSpace.md) {
            if let isPicked { PickMark(isPicked: isPicked) }

            thumbnail
                .frame(width: thumbnailWidth, height: thumbnailWidth * 1.5)
                .clipShape(.rect(cornerRadius: StoryArcRadius.sm))
                .overlay {
                    RoundedRectangle(cornerRadius: StoryArcRadius.sm)
                        .strokeBorder(theme.palette.borderSubtle, lineWidth: 1)
                }
                // The grid's mark, on the row. `design.md` asks for "downloaded state as a
                // small filled mark in one corner" and the list drew none, so switching
                // layout took away the one thing on the shelf that answers "can I read this
                // on a train". Not gated on the pick mark the way the grid's is: that cap is
                // on marks *over the artwork*, and here the tick is a separate element
                // leading the row rather than a third glyph on the cover. Android's list
                // row draws it on the same terms.
                .overlay(alignment: .bottomTrailing) {
                    if model.isOnDevice(publication) { OnDeviceMark() }
                    if publication.providerState != nil { ProviderMark() }
                }
                // `library-browsing`'s *The finished mark*, "same on list rows": the corner
                // a thumbnail this size still has room for. Withheld while picking, as the
                // grid's is — ``LibraryMarks/showsFinishedMark(isPicked:isFinished:)``.
                .overlay(alignment: .topLeading) {
                    if isFinished { FinishedMark() }
                }
                // `library-browsing` does not make dimming a property of a layout: a reader
                // who prefers rows does not stop needing to know which of their books will
                // open on a train. On the thumbnail alone, as in the grid — the title beside
                // it stays legible.
                .opacity(isReachableNow ? 1 : LibraryMarks.awayOpacity)
                .animation(
                    reduceMotion ? nil : .easeInOut(duration: StoryArcDuration.fast),
                    value: isReachableNow
                )

            VStack(alignment: .leading, spacing: StoryArcSpace.hair) {
                // The series' own name where the row stands for a series, as the grid's cell
                // is titled. ``CoverCell`` reads the same fall-through.
                Text(series?.name ?? publication.displayTitle)
                    .textRole(.body)
                    .foregroundStyle(theme.palette.textPrimary)
                    .lineLimit(textSize.isAccessibilitySize ? nil : 1)

                Text(subtitle)
                    .textRole(.caption)
                    .foregroundStyle(theme.palette.textTertiary)
                    .lineLimit(textSize.isAccessibilitySize ? nil : 1)
            }

            Spacer(minLength: 0)

            if isFinished {
                // The badge on the thumbnail is easy to miss beside a hundred percent that
                // reads the same as a number a reader has to stop and compare. The word says
                // it once, plainly, where the row is read rather than looked at.
                Text("library.cell.finished", bundle: .module)
                    .textRole(.caption)
                    .foregroundStyle(theme.palette.textSecondary)
            } else if let fraction = model.readFraction(of: publication) {
                // A number here rather than a bar: a list row is read, and "48%"
                // is quicker to read than a sliver of colour is to measure.
                Text("library.cell.progress \(Int(fraction * 100))", bundle: .module)
                    .textRole(.caption)
                    .monospacedDigit()
                    .foregroundStyle(theme.palette.textSecondary)
            }
        }
    }

    @ViewBuilder
    private var thumbnail: some View {
        if let cover {
            // Letterboxed, not cropped -- the same rule `CoverCell` draws the grid's cell by:
            // `.scaledToFill()` cut the edges off every cover whose proportion was not the
            // comic trim, and the row's cell is no less a cell for being read rather than
            // browsed.
            ZStack {
                theme.palette.surfaceSunken
                Image(decorative: cover, scale: 1).resizable().scaledToFit()
            }
        } else {
            theme.palette.surfaceRaised
        }
    }

    /// Whether this row is drawn at full brightness.
    ///
    /// The grid's rule, asked by the row. Internal so it can be asserted without a window.
    var isReachableNow: Bool { model.isReachableNow(publication) }

    /// Whether this row carries the finished badge.
    ///
    /// ``CoverCell/showsFinishedMark`` asks the same rule for the grid's cell; the list is
    /// not picked from a `Set<String>` the way the grid's `isPicked` sometimes is not-nil
    /// while empty, so this reads the same optional the grid's property does.
    var isFinished: Bool {
        LibraryMarks.showsFinishedMark(isPicked: isPicked, isFinished: model.isFinished(of: publication))
    }

    /// What the whole row says out loud, its two marks included.
    ///
    /// ``LibraryMarks/spoken(_:isOnDevice:isReadableNow:isFinished:isNotOnDevice:)``, not a
    /// second composition: one rule for grid and list.
    private var accessibilityLabel: String {
        LibraryMarks.spoken(
            [
                series?.name ?? publication.displayTitle,
                subtitle,
                model.readFraction(of: publication).map {
                    String(
                        localized: "library.cell.progress \(Int($0 * 100))",
                        bundle: .module.inChosenLanguage,
                        locale: .storyArc
                    )
                },
            ],
            isOnDevice: model.isOnDevice(publication),
            isReadableNow: isReachableNow,
            isFinished: model.isFinished(of: publication),
            isNotOnDevice: publication.providerState != nil
        )
    }

    /// What distinguishes this row from its neighbours, format included: in a list
    /// the artwork is too small to say what kind of publication this is.
    ///
    /// The source is last and only sometimes there. `library-browsing`: a publication
    /// "shows its source only when more than one source is configured" — with one source
    /// the word would be on every row and would separate nothing from nothing.
    var subtitle: String {
        // What the series holds, where the row stands for one. ``CoverCell/seriesCaption``
        // states the same count under a cover, from the same string.
        if let series {
            return String(localized: "shelves.count \(series.count)",
                          bundle: .module.inChosenLanguage, locale: .storyArc)
        }
        var parts: [String] = []
        if !publication.isOpenable {
            parts.append(publication.refusalSentence)
        }
        // ``seriesLine(for:)`` rather than the composition spelled out again: the row used
        // to compare the bare series against the title and then print the series *and the
        // number*, so a row titled `Ashfall #1` read `Ashfall #1 · Ashfall #1 · CBZ`. One
        // function, so the grid and the list cannot answer this differently again.
        if let series = seriesLine(for: publication) {
            parts.append(series)
        } else if let author = publication.authors.first {
            parts.append(author)
        }
        parts.append(publication.format.displayName)
        // No source here either. `library-browsing` says nothing on the shelf states which
        // source a publication came from, and the list is the shelf drawn as rows — the grid
        // losing the line while the list kept it would make the answer depend on a layout
        // toggle. Origin has one home now: the provenance line on the publication's page.
        return parts.joined(separator: " · ")
    }
}
