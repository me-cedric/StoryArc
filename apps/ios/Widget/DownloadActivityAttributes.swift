import ActivityKit

import StoryArcCore

/// The download queue's Live Activity. `offline-downloads`, *Progress outside the app*.
///
/// One activity for the whole queue, so there is nothing static to say: the content state is
/// the ``DownloadActivitySummary`` the app computes. This one file is compiled into the app,
/// which starts the activity, and into the widget extension, which draws it.
struct DownloadActivityAttributes: ActivityAttributes {
    typealias ContentState = DownloadActivitySummary
}
