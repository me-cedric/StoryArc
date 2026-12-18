import ActivityKit
import SwiftUI
import WidgetKit

import StoryArcCore

/// The download queue on the lock screen and in the Dynamic Island.
///
/// Only `.primary` and `.secondary`: a source that cannot be reached is a wait, drawn grey,
/// never red (`AGENTS.md` §2.3). A size nobody stated is a bar with no fill level.
struct DownloadActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: DownloadActivityAttributes.self) { context in
            DownloadActivityBody(summary: context.state)
                .padding()
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.bottom) {
                    DownloadActivityBody(summary: context.state)
                }
            } compactLeading: {
                Image(systemName: "arrow.down.circle")
            } compactTrailing: {
                DownloadActivityRing(summary: context.state)
            } minimal: {
                DownloadActivityRing(summary: context.state)
            }
        }
    }
}

struct DownloadActivityBody: View {
    let summary: DownloadActivitySummary

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("downloadActivity.titles \(summary.titles)")
                    .font(.headline)
                Spacer(minLength: 0)
                if summary.waiting {
                    Text("downloadActivity.waiting")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            }
            if let fraction = summary.fraction {
                ProgressView(value: fraction)
            } else {
                ProgressView()
                    .progressViewStyle(.linear)
            }
        }
    }
}

/// The small circle for the compact and minimal Dynamic Island.
struct DownloadActivityRing: View {
    let summary: DownloadActivitySummary

    var body: some View {
        if let fraction = summary.fraction {
            ProgressView(value: fraction)
                .progressViewStyle(.circular)
        } else {
            Image(systemName: "arrow.down.circle")
        }
    }
}
