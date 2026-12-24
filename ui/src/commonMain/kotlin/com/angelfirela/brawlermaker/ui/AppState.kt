package com.angelfirela.brawlermaker.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.angelfirela.brawlermaker.core.ApkGameFiles
import com.angelfirela.brawlermaker.core.BaseGame
import com.angelfirela.brawlermaker.core.Brawler
import com.angelfirela.brawlermaker.core.BrawlerMakerException
import com.angelfirela.brawlermaker.core.CustomModel
import com.angelfirela.brawlermaker.core.ErrorLog
import com.angelfirela.brawlermaker.core.ExportStage
import com.angelfirela.brawlermaker.core.Exporter
import com.angelfirela.brawlermaker.core.FolderGameFiles
import com.angelfirela.brawlermaker.core.GameData
import com.angelfirela.brawlermaker.core.GameFiles
import com.angelfirela.brawlermaker.core.Library
import com.angelfirela.brawlermaker.core.ModelPack
import com.angelfirela.brawlermaker.core.PackModel
import com.angelfirela.brawlermaker.core.Picture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class Screen { HOME, EDITOR, EXPORT, ABOUT }

enum class Step(val label: String) { BASICS("Basics"), LOOK("Look"), ATTACK("Attack"), SUPER("Super"), POWERS("Powers"), REVIEW("Review") }

sealed interface GameStatus {
    data object Missing : GameStatus
    data class Busy(val label: String, val progress: Float?, val canCancel: Boolean) : GameStatus
    /** [apk] is the file to build games from, or null when there are only loose game files. */
    data class Ready(val data: GameData, val files: GameFiles, val apk: File?, val folder: File?, val isOther: Boolean) : GameStatus {
        val is32BitOnly = (files as? ApkGameFiles)?.is32BitOnly == true
        val pictures = Pictures(data)
    }
    data class Failed(val message: String) : GameStatus
}

sealed interface ExportStatus {
    data object Idle : ExportStatus
    data class Running(val stage: ExportStage, val progress: Float?) : ExportStatus
    data class Done(val file: File, val isApk: Boolean) : ExportStatus
    data class Failed(val message: String) : ExportStatus
}

/** [harmless] is for a [confirm] button that doesn't throw anything away. */
class Notice(val title: String, val text: String, val confirm: String? = null, val harmless: Boolean = false, val onConfirm: () -> Unit = {})

/** All app state and actions. Must be used from the main thread; slow work moves itself off it. */
class AppState(val platform: Platform, private val scope: CoroutineScope, private val packLink: String = ModelPack.LINK) {
    val library = Library(platform.storage)
    val errors = ErrorLog(File(platform.storage, "errors.txt"), platform.about)

    var screen by mutableStateOf(Screen.HOME)
        private set
    var step by mutableStateOf(Step.BASICS)
    var brawlers by mutableStateOf(emptyList<Brawler>())
        private set
    var game by mutableStateOf<GameStatus>(GameStatus.Busy("Loading", null, canCancel = false))
        private set
    var export by mutableStateOf<ExportStatus>(ExportStatus.Idle)
        private set
    var showAdvanced by mutableStateOf(false)
    var notice by mutableStateOf<Notice?>(null)
    var draft by mutableStateOf<Brawler?>(null)
        private set
    var importingModel by mutableStateOf(false)
        private set

    /** The newer brawlers, once downloaded. */
    var pack by mutableStateOf<ModelPack?>(null)
        private set

    /** Null while not downloading, and negative while the size isn't known yet. */
    var packProgress by mutableStateOf<Float?>(null)
        private set
    private var packJob: Job? = null
    private var original: Brawler? = null
    private var gameJob: Job? = null
    private var exportJob: Job? = null

    val data: GameData? get() = (game as? GameStatus.Ready)?.data
    val pictures: Pictures? get() = (game as? GameStatus.Ready)?.pictures

    /** What will go in the game, and what can't because it uses things this version doesn't have. */
    val selected: List<Brawler> get() = brawlers.filter { it.includeInExport && problem(it) == null }
    val leftOut: List<Brawler> get() = brawlers.filter { it.includeInExport && problem(it) != null }
    val canGoBack: Boolean get() = notice != null || screen != Screen.HOME

    init {
        if (errors.crashed()) {
            notice = Notice("Brawler Maker crashed", "Sorry! Save the error log and send it on Discord, so it can be fixed.", "Save the log", harmless = true, ::saveErrors)
        }
        scope.launch {
            brawlers = withContext(Dispatchers.IO) { library.load() }
            pack = withContext(Dispatchers.IO) { library.modelPack.takeIf(File::isFile)?.let { runCatching { ModelPack.open(it) }.getOrNull() } }
            openGame()
        }
    }

    fun problem(brawler: Brawler): String? = data?.problems(brawler)?.firstOrNull()

    // ---- Base game ----

    val hasBaseGame: Boolean get() = library.baseApk.isFile
    val hasOtherGame: Boolean get() = library.otherGame.isFile

    /** Opens whichever game was used last. */
    private fun openGame() = if (library.usesOtherGame) useOtherGame() else useDownloadedGame()

    fun useDownloadedGame() = gameWork("Opening the game", canCancel = false) { openBaseGame() }

    fun useOtherGame() = gameWork("Opening the game", canCancel = false) { openOtherGame() }

    fun downloadGame() = gameWork("Downloading the game", canCancel = true) { progress ->
        BaseGame.download(library.baseApk, progress)
        openBaseGame()
    }

    fun pickGame() {
        scope.launch {
            val picked = platform.openFile("Choose a Brawl Stars v29 APK", listOf("apk", "zip")) ?: return@launch
            gameWork("Copying the game", canCancel = true) { progress ->
                picked.open().use { BaseGame.import(it, picked.size, library.baseApk, onProgress = progress) }
                openBaseGame()
            }
        }
    }

    /** Advanced: a different version of the game, or a ZIP of its CSV folders. */
    fun pickOtherGame() {
        scope.launch {
            val picked = platform.openFile("Choose a Brawl Stars APK or a ZIP of its CSV folders", listOf("apk", "zip")) ?: return@launch
            gameWork("Copying the game", canCancel = true) { progress ->
                picked.open().use { BaseGame.import(it, picked.size, library.otherGame, anyVersion = true, onProgress = progress) }
                openOtherGame()
            }
        }
    }

    fun pickGameFolder() {
        scope.launch {
            val folder = platform.openFolder() ?: return@launch
            gameWork("Reading the folder", canCancel = false) {
                val files = FolderGameFiles(folder)
                GameStatus.Ready(GameData.load(files), files, apk = null, folder = folder, isOther = false)
            }
        }
    }

    fun cancelGameWork() {
        val job = gameJob
        scope.launch {
            job?.cancel()
            openGame()
        }
    }

    private fun openBaseGame(): GameStatus {
        val status = if (hasBaseGame) ready(library.baseApk, isOther = false) else GameStatus.Missing
        library.usesOtherGame = false
        return status
    }

    private fun openOtherGame(): GameStatus = ready(library.otherGame, isOther = true).also { library.usesOtherGame = true }

    private fun ready(file: File, isOther: Boolean): GameStatus {
        val files = ApkGameFiles(file)
        return GameStatus.Ready(GameData.load(files), files, apk = file.takeIf { files.isApk }, folder = null, isOther = isOther)
    }

    private fun gameWork(label: String, canCancel: Boolean, work: ((Float) -> Unit) -> GameStatus) {
        val previous = gameJob
        gameJob = scope.launch {
            game = GameStatus.Busy(label, null, canCancel)
            previous?.cancelAndJoin()
            platform.keepAwake(true)
            try {
                game = withContext(Dispatchers.IO) {
                    work { progress ->
                        ensureActive()
                        game = GameStatus.Busy(label, progress, canCancel)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                game = GameStatus.Failed(describe(label, e))
            } finally {
                platform.keepAwake(false)
            }
        }
    }

    // ---- Brawlers ----

    fun newBrawler() {
        val game = data ?: return
        edit(game.newBrawler(), isNew = true)
    }

    fun edit(brawler: Brawler, isNew: Boolean = false) {
        if (data == null) return
        original = brawler.takeUnless { isNew }
        draft = brawler
        step = Step.BASICS
        screen = Screen.EDITOR
    }

    fun update(change: Brawler.() -> Brawler) {
        draft = draft?.change()
    }

    fun saveDraft() {
        val brawler = draft ?: return
        if (store(brawler.copy(name = brawler.name.trim()))) {
            draft = null
            screen = Screen.HOME
        }
    }

    fun toggle(brawler: Brawler) {
        store(brawler.copy(includeInExport = !brawler.includeInExport))
    }

    fun duplicate(brawler: Brawler) {
        store(brawler.copy(id = UUID.randomUUID().toString(), name = brawler.name + " 2"))
    }

    fun delete(brawler: Brawler) {
        notice = Notice("Delete ${brawler.name}?", "This can't be undone.", "Delete") {
            library.delete(brawler)
            brawlers = brawlers.filterNot { it.id == brawler.id }
        }
    }

    fun share(brawler: Brawler) = guarded {
        val name = brawler.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "brawler" }
        val file = File(library.exports, "$name.${Library.SHARE_EXTENSION}")
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            file.writeBytes(library.toShareFile(brawler))
        }
        try {
            platform.saveFile(file.name, file)?.let {
                notice = Notice("Saved", "Send $it to a friend. They can open it with Import.")
            }
        } finally {
            file.delete()
        }
    }

    fun importBrawler() = guarded {
        val picked = platform.openFile("Choose a .brawler file", listOf(Library.SHARE_EXTENSION)) ?: return@guarded
        val brawler = withContext(Dispatchers.IO) { library.importShared(picked.readLimited()) }
        brawlers = brawlers + brawler
    }

    fun importTexture() = guarded {
        val picked = platform.openFile("Choose a texture", Library.TEXTURE_TYPES) ?: return@guarded
        val name = withContext(Dispatchers.IO) { library.importTexture(picked.name, picked.readLimited()) }
        update { copy(customTexture = name) }
    }

    fun importPortrait() = guarded("Can't use that picture") {
        val picked = platform.openFile("Choose a picture", listOf("png", "jpg", "jpeg", "webp")) ?: return@guarded
        val name = withContext(Dispatchers.Default) {
            library.savePortrait(readPicture(picked.readLimited()) ?: throw BrawlerMakerException("That picture can't be read. Try a PNG or JPEG."))
        }
        update { copy(customPortrait = name) }
    }

    /** Makes a portrait from the brawler's own look, for models that the game has no icon for. */
    fun portraitFromModel(custom: CustomModel?) = guarded("Can't use that model") {
        val brawler = draft ?: return@guarded
        val scene = pictures?.sceneOf(library, brawler, custom) ?: throw BrawlerMakerException("The model can't be drawn, so it can't be a portrait either.")
        val name = withContext(Dispatchers.Default) { library.savePortrait(scene.portrait()) }
        update { copy(customPortrait = name) }
    }

    private val portraits = ConcurrentHashMap<String, Pictures.Drawn>()

    fun readyPortrait(name: String): Pictures.Drawn? = portraits[name]

    /** The picture behind a [Brawler.customPortrait]. */
    suspend fun portrait(name: String): Pictures.Drawn = withContext(Dispatchers.IO) {
        portraits.getOrPut(name) { Pictures.Drawn(library.readTexture(name)?.let(Picture::fromPng)?.asPortrait(300)?.toImage()) }
    }

    fun importModel() = guarded("Can't use that model") {
        val picked = platform.openFile("Choose a .glb model", listOf("glb")) ?: return@guarded
        importingModel = true
        try {
            val name = withContext(Dispatchers.Default) {
                library.saveModel(CustomModel.import(picked.readLimited(), ::readPicture).first)
            }
            // A texture made for the previous model wouldn't fit this one.
            update {
                // A new version of the same model most likely has the same problems.
                copy(customModel = name, customModelName = picked.name, customTexture = null, stillMoves = if (customModel == null) emptySet() else stillMoves)
            }
        } finally {
            importingModel = false
        }
    }

    val canDownloadPack: Boolean get() = packLink.isNotEmpty()

    fun downloadPack() {
        if (packJob?.isActive == true) return
        packJob = scope.launch {
            // Set in here, because a job that's cancelled before it starts doesn't clean up either.
            packProgress = -1f
            platform.keepAwake(true)
            try {
                pack = withContext(Dispatchers.IO) { ModelPack.download(library.modelPack, packLink) { ensureActive(); packProgress = it } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                notice = Notice("Couldn't get the newer brawlers", describe("Newer brawlers", e))
            } finally {
                platform.keepAwake(false)
                packProgress = null
            }
        }
    }

    fun cancelPack() { packJob?.cancel() }

    /** Uses a copy of the model, so the brawler doesn't need the pack anymore. */
    fun usePackModel(model: PackModel) = guarded("Can't use that model") {
        val from = pack ?: return@guarded
        importingModel = true
        try {
            val name = withContext(Dispatchers.Default) { library.saveModel(CustomModel.import(from.model(model.id), ::readPicture).first) }
            update { copy(customModel = name, customModelName = model.name, customTexture = null, size = model.size, stillMoves = emptySet()) }
        } finally {
            importingModel = false
        }
    }

    private fun PickedFile.readLimited(): ByteArray {
        if (size > MAX_IMPORT) throw BrawlerMakerException("That file is too big. The limit is ${MAX_IMPORT / 1024 / 1024} MB.")
        return open().use { it.readBytes() }
    }

    private fun store(brawler: Brawler): Boolean = try {
        library.save(brawler)
        brawlers = if (brawlers.any { it.id == brawler.id }) brawlers.map { if (it.id == brawler.id) brawler else it } else brawlers + brawler
        true
    } catch (e: Throwable) {
        notice = Notice("Couldn't save", describe("Saving ${brawler.name}", e))
        false
    }

    // ---- Export ----

    fun openExport() {
        if (exportJob?.isActive != true) export = ExportStatus.Idle
        screen = Screen.EXPORT
    }

    fun exportApk() {
        val ready = game as? GameStatus.Ready ?: return
        val apk = ready.apk ?: return
        val brawlers = selected
        runExport(if (ready.isOther) "BrawlStars-BrawlerMaker.apk" else "BrawlStars-v29-BrawlerMaker.apk", isApk = true) { output, progress ->
            Exporter.exportApk(apk, brawlers, library::readTexture, output, progress)
        }
    }

    fun exportFiles() {
        val ready = game as? GameStatus.Ready ?: return
        val brawlers = selected
        runExport("BrawlerMaker-files.zip", isApk = false) { output, _ ->
            output.parentFile?.mkdirs()
            Exporter.exportFiles(ready.files, brawlers, library::readTexture, output)
        }
    }

    fun saveExport(done: ExportStatus.Done) = guarded {
        platform.saveFile(done.file.name, done.file)?.let { notice = Notice("Saved", it) }
    }

    fun install(done: ExportStatus.Done) = guarded { platform.install(done.file) }

    private fun runExport(name: String, isApk: Boolean, work: (File, (ExportStage, Float?) -> Unit) -> Unit) {
        if (exportJob?.isActive == true) return
        export = ExportStatus.Running(ExportStage.BUILDING, null)
        exportJob = scope.launch {
            platform.keepAwake(true)
            try {
                val output = File(library.exports, name)
                withContext(Dispatchers.IO) { work(output) { stage, progress -> export = ExportStatus.Running(stage, progress) } }
                export = ExportStatus.Done(output, isApk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                export = ExportStatus.Failed(describe("Building the game", e))
            } finally {
                platform.keepAwake(false)
            }
        }
    }

    // ---- Navigation ----

    fun openAbout() { screen = Screen.ABOUT }

    fun back() {
        when {
            notice != null -> notice = null
            screen == Screen.EDITOR && step != Step.BASICS -> step = Step.entries[step.ordinal - 1]
            screen == Screen.EDITOR -> closeEditor()
            // An export keeps running; its screen simply can't be left until it's finished.
            screen == Screen.EXPORT && export is ExportStatus.Running -> Unit
            else -> screen = Screen.HOME
        }
    }

    fun closeEditor() {
        val untouched = draft == original || (original == null && draft?.name.isNullOrBlank())
        if (untouched) leaveEditor() else {
            notice = Notice("Discard changes?", "Your changes to this brawler haven't been saved.", "Discard", onConfirm = ::leaveEditor)
        }
    }

    private fun leaveEditor() {
        draft = null
        screen = Screen.HOME
    }

    private fun guarded(failure: String = "Something went wrong", work: suspend () -> Unit) {
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                notice = Notice(failure, describe(failure, e))
            }
        }
    }

    fun saveErrors() = guarded {
        platform.saveFile("BrawlerMaker-errors.txt", errors.file)?.let { notice = Notice("Saved", it) }
    }

    /** What to tell the user. Anything they didn't cause themselves also goes in the error log. */
    private fun describe(doing: String, e: Throwable): String {
        if (e !is BrawlerMakerException || e.cause != null) errors.add(doing, e)
        return when (e) {
            is BrawlerMakerException -> e.message.orEmpty()
            is OutOfMemoryError -> "There isn't enough memory for this. Close other apps and try again, or use fewer imported models."
            else -> e.message?.takeIf(String::isNotBlank) ?: e::class.java.simpleName
        }
    }

    private companion object {
        const val MAX_IMPORT = 64L * 1024 * 1024
    }
}
