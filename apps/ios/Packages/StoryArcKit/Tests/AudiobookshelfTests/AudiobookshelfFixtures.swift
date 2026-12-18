/// Recorded answers of the Audiobookshelf API, as its documentation shows them (read 2026-12-18).
/// Android's `AbsFixtures` holds the same JSON.
enum AbsFixtures {
    // swiftlint:disable:next line_length
    static let login = #"{"user":{"id":"root","username":"root","type":"root","token":"tok123","mediaProgress":[],"permissions":{"download":true}},"userDefaultLibraryId":"lib_1","serverSettings":{"version":"2.2.5"},"Source":"docker"}"#

    // swiftlint:disable:next line_length
    static let libraries = #"{"libraries":[{"id":"lib_1","name":"Books","mediaType":"book","displayOrder":1},{"id":"lib_2","name":"Shows","mediaType":"podcast","displayOrder":2}]}"#

    // swiftlint:disable:next line_length
    static let items = #"{"results":[{"id":"li_1","ino":"649","libraryId":"lib_1","mediaType":"book","media":{"metadata":{"title":"Wizards First Rule","authorName":"Terry Goodkind","narratorName":"Sam Tsoutsouvas","genres":["Fantasy"]},"coverPath":"/a/cover.jpg","numTracks":2,"numChapters":2,"duration":12000.946,"size":96010240}}],"total":1,"limit":50,"page":0,"sortBy":"media.metadata.title"}"#

    // swiftlint:disable:next line_length
    static let item = #"{"id":"li_1","mediaType":"book","media":{"metadata":{"title":"Wizards First Rule","authorName":"Terry Goodkind"},"duration":300.0,"audioFiles":[{"index":1,"ino":"11","metadata":{"filename":"01.mp3","size":10},"duration":100.0},{"index":2,"ino":"12","metadata":{"filename":"02.mp3"},"duration":200.0}],"chapters":[{"id":0,"start":0,"end":150.5,"title":"One"},{"id":1,"start":150.5,"end":300,"title":"Two"}]}}"#

    // swiftlint:disable:next line_length
    static let progress = #"{"id":"li_1","libraryItemId":"li_1","episodeId":null,"duration":300.0,"progress":0.5,"currentTime":150.0,"isFinished":false,"hideFromContinueListening":false,"lastUpdate":1668330152157,"startedAt":1668120083771,"finishedAt":null}"#
}
