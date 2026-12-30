import Testing

@testable import LibraryFeature

/// `background-activity`: one place says what the app is doing. Case for case with Android's
/// `ActivityJobsTest`.
@Suite("Activity jobs rank, read and expire")
@MainActor
struct ActivityJobsTests {
    private func job(
        _ id: String,
        _ kind: ActivityKind,
        _ state: ActivityState = .running,
        progress: ActivityProgress = .indeterminate,
        title: String? = nil,
        step: String? = nil
    ) -> ActivityJob {
        ActivityJob(id: id, kind: kind, title: title ?? id, step: step, progress: progress, state: state)
    }

    @Test("No jobs give no line")
    func noJobs() {
        #expect(ActivityJobs.line(of: []) == nil)
    }

    @Test("A comic being opened leads a source read, which leads a sync, which leads downloads")
    func kindsLeadInOrder() {
        let all = [
            job("p", .pendingPositions), job("d", .downloads), job("l", .librarySync),
            job("s", .sourceRead), job("o", .openFetch)
        ]
        #expect(ActivityJobs.lead(of: all)?.id == "o")
        #expect(ActivityJobs.lead(of: all.filter { $0.id != "o" })?.id == "s")
        #expect(ActivityJobs.lead(of: all.filter { !["o", "s"].contains($0.id) })?.id == "l")
        #expect(ActivityJobs.lead(of: all.filter { ["d", "p"].contains($0.id) })?.id == "d")
    }

    @Test("A failed job leads only when nothing runs")
    func failedLeadsLast() {
        let failed = job("f", .sourceRead, .failed)
        #expect(ActivityJobs.lead(of: [failed, job("r", .downloads)])?.id == "r")
        #expect(ActivityJobs.lead(of: [failed])?.id == "f")
        #expect(ActivityJobs.lead(of: [job("w", .sourceRead, .waiting), failed])?.id == "f")
    }

    @Test("The line counts the others")
    func countsOthers() {
        let jobs = [job("a", .sourceRead), job("b", .downloads), job("c", .librarySync)]
        #expect(ActivityJobs.line(of: jobs)?.more == 2)
        #expect(ActivityJobs.line(of: Array(jobs.prefix(1)))?.more == 0)
    }

    @Test("A fraction is a percentage and a count is a count")
    func percentages() {
        #expect(ActivityProgress.fraction(0.4).percent == 40)
        #expect(ActivityProgress.fraction(1.7).percent == 100)
        #expect(ActivityProgress.fraction(-1).percent == 0)
        #expect(ActivityProgress.count(done: 3, of: 12).percent == 25)
        #expect(ActivityProgress.count(done: 0, of: 0).percent == 0)
        #expect(ActivityProgress.indeterminate.percent == nil)
    }

    @Test("A waiting job is grey and a failed one is marked")
    func waitingAndFailed() {
        #expect(ActivityJobs.line(of: [job("w", .sourceRead, .waiting)])?.waiting == true)
        #expect(ActivityJobs.line(of: [job("w", .sourceRead, .waiting)])?.failed == false)
        #expect(ActivityJobs.line(of: [job("f", .sourceRead, .failed)])?.failed == true)
    }

    @Test("A title never holds an address or a key")
    func redaction() {
        let safe = ActivityText.safe(
            "Attic http://192.168.1.4:5000/api/Plugin?apiKey=abc123 and https://x.example/a?token=zz"
        )
        #expect(!safe.contains("http"))
        #expect(!safe.contains("abc123"))
        #expect(!safe.contains("zz"))
        #expect(safe.hasPrefix("Attic"))
        #expect(ActivityText.safe("Attic key=hidden") == "Attic key=hidden")
        #expect(ActivityText.safe("Attic apiKey=abc123") == "Attic")
    }

    @Test("A finished job leaves and a failed job stays")
    func lifecycle() {
        let ledger = ActivityJobs()
        ledger.start(job("a", .sourceRead))
        ledger.start(job("b", .downloads))
        ledger.finish("a")
        #expect(ledger.jobs.map(\.id) == ["b"])
        ledger.fail("b", reason: "No answer")
        #expect(ledger.jobs.first?.state == .failed)
        #expect(ledger.jobs.first?.step == "No answer")
        ledger.dismiss("b")
        #expect(ledger.jobs.isEmpty)
    }

    @Test("An update changes one job and a start with the same id replaces it")
    func updates() {
        let ledger = ActivityJobs()
        ledger.start(job("a", .sourceRead, title: "Attic"))
        ledger.update("a", step: "Series 3 of 40", progress: .count(done: 3, of: 40))
        #expect(ledger.jobs.first?.step == "Series 3 of 40")
        ledger.start(job("a", .sourceRead, title: "Attic again"))
        #expect(ledger.jobs.count == 1)
        #expect(ledger.jobs.first?.title == "Attic again")
        ledger.update("missing", step: "x")
        #expect(ledger.jobs.count == 1)
    }

    @Test("A job title is made safe when it starts")
    func startRedacts() {
        let ledger = ActivityJobs()
        ledger.start(job("a", .sourceRead, title: "Attic http://h/x?apiKey=k"))
        #expect(ledger.jobs.first?.title == "Attic")
    }
}
