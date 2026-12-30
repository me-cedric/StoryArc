internal import SwiftUI

internal import DesignSystem
internal import StoryArcCore

// One publication in the grid.
//
// Split out of `CoverGrid.swift`, which had reached the 400-line cap this project enforces
// once search grouping and bulk selection both landed in it. The division is the one the
// file already made: the grid is a layout, the cell is a publication.

/// One publication in the grid.
struct CoverCell: View {
    /// The server whose list just refused this publication, if one did.
    @State private var refusedServer: String?
    @State private var restarting: Publication?

    @Environment(\.theme) private var theme
    /// Set by the Library split's shelf column, where a value link finds no destination.
    @Environment(\.openPublicationRoute) private var openRoute
    @Environment(\.openSeriesRoute) private var openSeries
    /// A source coming back should not make a cover flick to full brightness — but a reader
    /// who asked for less motion gets the change with no crossfade at all.
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let publication: Publication
    let model: LibraryModel
    let maxPixelSize: Int

    /// Whether this one is picked, or `nil` when the library is not in selection mode.
    var isPicked: Bool?
    var onToggle: (Publication) -> Void = { _ in }
    /// The series this cell stands for, when it stands for one.
    ///
    /// `library-browsing`: a series "is listed once, as a single cell carrying the series'
    /// own artwork and how many publications it holds". A cell that stands for a series is
    /// named for the series, captioned with the count, and leads to the series rather than
    /// to whichever issue happens to lead it.
    var series: (name: String, count: Int)?
    /// Removes this publication from the shelf the grid is drawing, or `nil` on the
    /// library's own grid. See ``CoverGrid/onRemoveFromShelf``.
    var onRemoveFromShelf: (() -> Void)?

    @State private var cover: CGImage?
    /// The cover load this cell last made. A key, not a flag: the key changes when the reader
    /// chooses or removes this publication's cover, and the cell must then ask again.
    @State private var loadedKey: String?

    /// The cell, and what a tap on it does.
    ///
    /// **A cover leads to the publication's page, not to the reader.** `publication-detail`
    /// makes that the rule for every cover on every surface, and separates it from resuming:
    /// a reader who chooses *Keep reading* has already decided, and that affordance still
    /// opens the book directly. This is the other verb — "what is this", not "carry on".
    ///
    /// A link rather than a callback, so the enclosing stack's single `PublicationRoute`
    /// registration does the work and this cell does not have to know what a publication's
    /// page is made of. It is also what gets the cell the system's own link behaviour, which
    /// a tap gesture never had.
    ///
    /// One case still does not navigate: while the reader is picking, a tap picks, because
    /// opening a page mid-selection would throw away everything chosen so far.
    ///
    /// **A publication no decoder can open used to be untappable too, and that was wrong.**
    /// The argument was that `publication-formats` requires a named refusal, the caption
    /// already carries it, and the page would be "a second place to read the same refusal".
    /// It is not a second place — it is the place. `publication-detail` requires the page
    /// reachable "from every surface that shows a publication", and the page answers a
    /// refusal properly: `DetailActions` draws **no primary action at all** for one
    /// (`primary` returns `EmptyView`) and states the named refusal under it. A cover that
    /// leads nowhere is a cover a reader taps twice and then wonders about.
    ///
    /// Android removed this same gate, for this reason, and the two platforms had been
    /// disagreeing about the one case the page was extended to cover.
    var body: some View {
        Group {
            if isPicked == nil {
                if let openRoute {
                    // Inside the Library split, whose shelf column declares no destination and
                    // whose value links therefore go nowhere — see ``OpenPublicationRoute``.
                    //
                    // A series takes the same road. Falling through to the publication
                    // branch here is what made a series cell open the issue leading it,
                    // which every unit test passed and a simulator caught in one tap.
                    if let series, let openSeries {
                        Button { openSeries(SeriesRoute(name: series.name)) } label: { cell }
                            .buttonStyle(.plain)
                    } else {
                        Button { openRoute(PublicationRoute(publication)) } label: { cell }
                            .buttonStyle(.plain)
                    }
                } else {
                    // A cell standing for a series leads to the series, not to whichever
                    // issue happens to lead it.
                    if let series {
                        NavigationLink(value: SeriesRoute(name: series.name)) { cell }
                            .buttonStyle(.plain)
                    } else {
                        NavigationLink(value: PublicationRoute(publication)) { cell }
                            .buttonStyle(.plain)
                    }
                }
            } else {
                cell
                    .contentShape(.rect)
                    .onTapGesture { if isPicked != nil { onToggle(publication) } }
            }
        }
        // `collections-and-reading-lists`: a publication "may belong to any number of
        // collections", and this is where a reader says so. Only shown when there is
        // somewhere to add it to — a menu whose only content is "you have no collections"
        // is a menu that wastes a long press. Absent while picking: the bar below is
        // already offering the same actions for everything that is picked.
        .contextMenu {
            if isPicked == nil {
                PublicationActionMenu(
                    model: model,
                    publication: publication,
                    onRemoveFromShelf: onRemoveFromShelf,
                    onRefused: { server, _ in refusedServer = server },
                    onRestart: { restarting = publication }
                )
            }
        } preview: {
            if isPicked == nil {
                PublicationPreviewCard(publication: publication, model: model)
            }
        }
        // `reading-progress` requires the clear to be confirmed. In a modifier rather than
        // written out here, because `CoverList` offers the same action and a second copy of
        // this dialog is a second thing to get wrong — which is how the list came to have
        // the button and none of the rest of it.
        .restartConfirmation($restarting, model: model)
        .refusedByServer($refusedServer, model: model, publication: publication)
        // One label for the whole cell. Read as three separate elements it would
        // announce the title, then the format, then an unlabelled image.
        .accessibilityElement(children: .combine)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityAddTraits(publication.isOpenable ? .isButton : [])
        // Spoken, because a tick in the corner of a cover is invisible to VoiceOver and
        // "is this one picked" is the only question selection mode asks.
        .accessibilityAddTraits(isPicked == true ? .isSelected : [])
        .task(id: model.coverLoadKey(for: publication)) {
            let key = model.coverLoadKey(for: publication)
            guard loadedKey != key else { return }
            loadedKey = key
            cover = await model.cover(for: publication, maxPixelSize: maxPixelSize)
        }
    }

    /// The artwork, its marks, and the caption under them.
    private var cell: some View {
        VStack(alignment: .leading, spacing: StoryArcSpace.xs) {
            artwork
                // 2:3 is the comic and book proportion. Fixing it here means a
                // cell reserves its space before its cover arrives, so the grid
                // does not reflow as images land.
                .aspectRatio(2.0 / 3.0, contentMode: .fit)
                .frame(maxWidth: .infinity)
                // `design.md`: "Cover radius stays at 4 pt on purpose. A comic
                // cover is printed stock." `StoryArcRadius.cover` is that 4 pt,
                // and it had been defined and then used by nothing — the cell
                // rounded artwork to `md`, 10 pt, which is an app icon.
                .clipShape(.rect(cornerRadius: StoryArcRadius.cover))
                .overlay {
                    // A hairline rather than a shadow: a pale cover on a pale
                    // surface needs an edge, and a shadow under every cell reads
                    // as noise at grid density.
                    RoundedRectangle(cornerRadius: StoryArcRadius.cover)
                        .strokeBorder(theme.palette.borderSubtle, lineWidth: 1)
                }
                .overlay(alignment: .bottom) {
                    // Withheld once finished: the badge in the opposite corner is what a
                    // finished cover says now, and a full rail underneath it would be the
                    // same fact twice — see ``showsFinishedMark``.
                    if let fraction = model.readFraction(of: publication), !showsFinishedMark {
                        ProgressBar(fraction: fraction)
                    }
                }
                .overlay(alignment: .topLeading) {
                    if showsFinishedMark { FinishedMark() }
                }
                .overlay(alignment: .topTrailing) {
                    if let isPicked { PickMark(isPicked: isPicked) }
                }
                // `design.md` asks for "downloaded state as a small filled mark in one
                // corner", and the palette calls `status/downloaded` "the one badge
                // permitted to compete with cover art". Neither platform drew it.
                //
                // Not while picking. `library-browsing` lets a cover carry "at most two
                // marks: how far the reader has got, and whether it can be read with no
                // network", and "no third mark is added to a cover for any reason" — so
                // the pick mark is not an addition to that pair, it is a substitution
                // into it. This one is what gives, because availability answers a
                // browsing question and the reader has stopped browsing: the only
                // question selection mode asks is which covers are picked. The progress
                // rail stays, because it is the rail along the artwork's foot rather
                // than a second glyph in the trailing corners, and because how far in a
                // cover is remains how a reader finds the ones they meant to pick.
                //
                // Spoken either way — see ``accessibilityLabel``. A mark withheld to keep
                // the artwork legible is not a fact withheld.
                .overlay(alignment: .bottomTrailing) {
                    if showsOnDeviceMark { OnDeviceMark() }
                    if showsProviderMark { ProviderMark() }
                }
                // `library-browsing`: a publication that is neither on the device nor
                // currently reachable "is dimmed and still selectable", and "dimming is the
                // only difference — it is not moved, grouped apart, or badged as an error".
                //
                // On the artwork and its marks, and not on the caption below: a publication a
                // reader cannot open right now is still one whose title they have to be able
                // to read in order to shelve it or queue it. Android dims the same block.
                //
                // Here rather than on the shelf above, which is the whole of the fix. The dim
                // was applied by ``SectionedShelf``, whose one call site is gated on a grid of
                // more than twelve items — so a short library, every search result and the
                // entire list layout drew unreachable publications at full brightness. A rule
                // that lives in a layout reaches one layout.
                .opacity(isReachableNow ? 1 : LibraryMarks.awayOpacity)
                // A source coming back should not make a cover flick to full brightness.
                // Android animates the same change on its own motion scheme.
                .animation(
                    reduceMotion ? nil : .easeInOut(duration: StoryArcDuration.fast),
                    value: isReachableNow
                )

            VStack(alignment: .leading, spacing: StoryArcSpace.hair) {
                Text(series?.name ?? publication.displayTitle)
                    .textRole(.footnote)
                    .foregroundStyle(theme.palette.textPrimary)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)

                if let subtitle = seriesCaption ?? subtitle {
                    Text(subtitle)
                        .textRole(.caption)
                        .foregroundStyle(theme.palette.textTertiary)
                        .lineLimit(1)
                }
            }
        }
    }

    @ViewBuilder
    private var artwork: some View {
        if let cover {
            // Letterboxed, not cropped. `design.md`: "Manga volumes and EPUB covers
            // vary. The cell crops to a consistent shape and letterboxes onto
            // `surfaceSunken` rather than distorting art." `.scaledToFill()` inside a
            // fixed 2:3 frame did the opposite — it cut the edges off every cover whose
            // proportion was not the comic trim, which is most of a manga shelf and
            // every square EPUB. The artwork is the interface; a well behind it is a
            // cheaper price than a crop through it.
            ZStack {
                theme.palette.surfaceSunken

                Image(decorative: cover, scale: 1)
                    .resizable()
                    .scaledToFit()
            }
        } else {
            // The shared well rather than an empty rectangle, and rather than this cell's
            // own idea of one — see ``CoverlessWell``, which is in `DesignSystem` so that
            // the publication page and the player draw the same thing.
            //
            // It used to set the **title** into the well, which is what the September sweep
            // found: `Foreign Codec` inside the well and `Foreign Codec` again in the caption
            // eight points below it. The caption is where the title belongs on a shelf; what
            // the well can say that the caption cannot is what kind of publication this is.
            CoverlessWell(format: publication.format)
        }
    }

    /// Whether this cover carries the downloaded mark.
    ///
    /// A named rule rather than a condition inline in the body, because it *is* a rule:
    /// `library-browsing` caps a cover at two marks, and a view body is not somewhere a
    /// cap can be asserted. This is the assertable half of it.
    var showsOnDeviceMark: Bool {
        isPicked == nil && model.isOnDevice(publication)
    }

    /// Whether this cover says its file is still with the provider, not on this device.
    var showsProviderMark: Bool {
        isPicked == nil && publication.providerState == .notDownloaded
    }

    /// Whether this cover carries the finished badge.
    ///
    /// `library-browsing`'s *The finished mark*: legible at a glance, on every surface that
    /// draws a finished publication. ``LibraryMarks/showsFinishedMark(isPicked:isFinished:)``
    /// decides it, not this property — a rule asked by two views has to live where both can
    /// reach it, which is why the property here only asks.
    var showsFinishedMark: Bool {
        LibraryMarks.showsFinishedMark(isPicked: isPicked, isFinished: model.isFinished(of: publication))
    }

    /// Whether this cover is drawn at full brightness.
    ///
    /// Asked by the cell rather than handed to it, which is the point: the shelf above no
    /// longer decides whether the rule applies, so every grid — sectioned, plain and search
    /// results alike — answers it the same way. Internal so it can be asserted without a
    /// window, like ``showsOnDeviceMark`` beside it.
    var isReachableNow: Bool { model.isReachableNow(publication) }

    /// The second line: what distinguishes this row from its neighbours.
    ///
    /// Internal rather than private so the fall-through can be asserted without a window:
    /// which of the two facts a cover states under its title is the substance of the
    /// caption, and a view body is not somewhere that can be checked.
    /// The caption: what the series holds, or what the publication is.
    var seriesCaption: String? {
        series.map {
            String(
                localized: "shelves.count \($0.count)",
                bundle: .module.inChosenLanguage,
                locale: .storyArc
            )
        }
    }

    var subtitle: String? {
        if !publication.isOpenable {
            // Said plainly rather than shown as a broken cover. `publication-formats`
            // requires a named refusal, and a grid cell is where a user meets it.
            return publication.refusalSentence
        }
        // The author when the series line would only repeat the title — the same
        // fall-through the no-series case has always taken.
        return seriesLine(for: publication) ?? publication.authors.first
    }

    /// What the whole cell says out loud.
    ///
    /// The two marks are appended by ``LibraryMarks/spoken(_:isOnDevice:isReadableNow:)``
    /// rather than here, so the list layout speaks the same two sentences from the same
    /// rule — and so the unavailability fact rides the **label** rather than the
    /// `accessibilityHint` it used to, which VoiceOver announces last and, for a reader who
    /// has turned hints off, not at all.
    ///
    /// No source. `library-browsing`: "nothing on the shelf states which source a
    /// publication came from" — and a fact removed from the artwork but left in the spoken
    /// label is the same leak, read aloud. The publication's own page carries the one
    /// provenance line, for every reader alike.
    private var accessibilityLabel: String {
        LibraryMarks.spoken(
            [
                series?.name ?? publication.displayTitle,
                subtitle,
                publication.format.displayName,
                // Progress is spoken, because a bar at the foot of a cover is invisible to
                // anyone using VoiceOver and "how far in am I" is the whole point of it.
                model.readFraction(of: publication).map {
                    String(
                        localized: "library.cell.progress \(Int($0 * 100))",
                        bundle: .module.inChosenLanguage,
                        locale: .storyArc
                    )
                },
                publication.pageCount.map {
                    String(localized: "library.cell.pages \($0)", bundle: .module.inChosenLanguage, locale: .storyArc)
                },
            ],
            isOnDevice: model.isOnDevice(publication),
            isReadableNow: isReachableNow,
            isFinished: model.isFinished(of: publication),
            isNotOnDevice: publication.providerState == .notDownloaded
        )
    }
}
