package app.storyarc

import app.storyarc.core.audiobookshelf.AbsOrigin
import app.storyarc.core.model.Publication
import app.storyarc.feature.library.AudiobookshelfSourcePage
import app.storyarc.feature.library.LibraryViewModel
import java.io.File

/**
 * Before a kept Audiobookshelf book plays, asks its server where the listener got to and lets the
 * book report from then on (task 8.4). Any other book has no origin note in its folder and passes.
 */
internal suspend fun pullFromAudiobookshelf(
    library: LibraryViewModel,
    dependencies: AppDependencies,
    publication: Publication,
    path: String,
) {
    val folder = File(path)
    val origin = AbsOrigin.read(folder) ?: return
    val account = library.registry.value.sources.firstOrNull { it.id.toString() == origin.sourceId }
        ?.let { AudiobookshelfSourcePage.of(it, dependencies.credentials)?.account } ?: return
    dependencies.audiobookshelf.openedKept(publication, folder, account, dependencies.progress)
}
