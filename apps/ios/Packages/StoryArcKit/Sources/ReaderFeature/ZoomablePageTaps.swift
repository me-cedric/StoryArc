#if os(iOS)
internal import UIKit

// The tap recognisers and the panel zoom. Split out of `ZoomablePage.swift`, which had
// reached the 400-line cap, the way `ZoomablePageSelection.swift` and `ZoomablePageSwipe.swift` were.
extension ScrollingPage {
    /// The three tap recognisers, and the split between the last two is deliberate.
    ///
    /// Requiring a single tap to wait for the double tap to fail delays *every* tap by the
    /// double-tap interval. On the centre that costs nothing a reader notices; on an edge it
    /// means a page turn arriving a third of a second after the finger lifts, which feels
    /// broken — and `comic-reader` treats the edge tap as a turn, not as a menu. An edge tap
    /// also cannot be the first half of a zoom, so it has nothing to wait for.
    func addTaps(to scrollView: UIScrollView, coordinator: Coordinator) {
        let doubleTap = UITapGestureRecognizer(
            target: coordinator,
            action: #selector(Coordinator.handleDoubleTap(_:))
        )
        doubleTap.numberOfTapsRequired = 2
        scrollView.addGestureRecognizer(doubleTap)

        let edgeTap = UITapGestureRecognizer(
            target: coordinator,
            action: #selector(Coordinator.handleSingleTap(_:))
        )
        edgeTap.delegate = coordinator
        scrollView.addGestureRecognizer(edgeTap)
        coordinator.edgeTap = edgeTap

        let centreTap = UITapGestureRecognizer(
            target: coordinator,
            action: #selector(Coordinator.handleSingleTap(_:))
        )
        centreTap.require(toFail: doubleTap)
        centreTap.delegate = coordinator
        scrollView.addGestureRecognizer(centreTap)
        coordinator.centreTap = centreTap
    }
}

extension ScrollingPage.Coordinator {
    /// Moves the zoom to the panel asked for, or back to the fit when none is. Waits for a laid-out view.
    func syncFocus(_ scrollView: UIScrollView) {
        guard wantedFocus != appliedFocus, scrollView.bounds.width > 0, let owed else { return }
        appliedFocus = wantedFocus
        guard let region = wantedFocus else {
            scrollView.setZoomScale(owed.fitScale(upTo: scrollView.maximumZoomScale), animated: animatesFocus)
            return
        }
        scrollView.zoom(
            to: panelZoomRect(region, image: owed.imageSize, viewport: owed.viewport),
            animated: animatesFocus
        )
    }
}
#endif
