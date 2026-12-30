import Foundation

/// Holds a running download task and the observation of its byte count, and cancels it.
final class DownloadWatch: @unchecked Sendable {
    private let lock = NSLock()
    private var task: URLSessionDownloadTask?
    private var observation: NSKeyValueObservation?
    private var cancelled = false

    func start(_ task: URLSessionDownloadTask, _ onProgress: @escaping @Sendable (Int64, Int64) -> Void) {
        lock.lock()
        defer { lock.unlock() }
        self.task = task
        observation = task.observe(\.countOfBytesReceived) { task, _ in
            onProgress(task.countOfBytesReceived, task.countOfBytesExpectedToReceive)
        }
        if cancelled { task.cancel() } else { task.resume() }
    }

    func cancel() {
        lock.lock()
        defer { lock.unlock() }
        cancelled = true
        task?.cancel()
    }
}
