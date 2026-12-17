package com.fatih.fatixvid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class EditorState {
    var project by mutableStateOf(Project())
        private set
    var selectedClipId by mutableStateOf<Long?>(null)
    var selectedOverlayId by mutableStateOf<Long?>(null)
    var timeMs by mutableLongStateOf(0L)
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private val undoStack = ArrayList<Project>()
    private val redoStack = ArrayList<Project>()
    private var nextId = 1L
    private var liveOpen = false

    fun newId(): Long = nextId++

    private fun refreshFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    private fun pushUndo() {
        undoStack.add(project)
        if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear()
        refreshFlags()
    }

    private fun fixSelection() {
        if (selectedClipId != null && project.clips.none { it.id == selectedClipId }) selectedClipId = null
        if (selectedOverlayId != null && project.overlays.none { it.id == selectedOverlayId }) selectedOverlayId = null
        timeMs = timeMs.coerceIn(0L, project.totalMs)
    }

    /** Perubahan sekali jadi (masuk riwayat undo). */
    fun edit(f: (Project) -> Project) {
        liveOpen = false
        pushUndo()
        project = f(project)
        fixSelection()
    }

    /** Perubahan berkelanjutan (slider / geser): hanya satu entri undo per gestur. */
    fun liveEdit(f: (Project) -> Project) {
        if (!liveOpen) {
            pushUndo()
            liveOpen = true
        }
        project = f(project)
        fixSelection()
    }

    fun endLive() {
        liveOpen = false
    }

    fun undo() {
        liveOpen = false
        if (undoStack.isEmpty()) return
        redoStack.add(project)
        project = undoStack.removeAt(undoStack.lastIndex)
        refreshFlags()
        fixSelection()
    }

    fun redo() {
        liveOpen = false
        if (redoStack.isEmpty()) return
        undoStack.add(project)
        project = redoStack.removeAt(redoStack.lastIndex)
        refreshFlags()
        fixSelection()
    }

    // ---- Klip ----
    fun updateClip(id: Long, live: Boolean = false, f: (Clip) -> Clip) {
        val g = { p: Project -> p.copy(clips = p.clips.map { if (it.id == id) f(it) else it }) }
        if (live) liveEdit(g) else edit(g)
    }

    fun splitAtPlayhead(): Boolean {
        val p = project
        if (p.clips.isEmpty()) return false
        val (idx, local) = p.locate(timeMs)
        val c = p.clips[idx]
        val cut = c.trimStartMs + (local * c.speed).toLong()
        val minSrc = (300 * c.speed).toLong()
        if (cut - c.trimStartMs < minSrc || c.trimEndMs - cut < minSrc) return false
        val a = c.copy(trimEndMs = cut)
        val b = c.copy(id = newId(), trimStartMs = cut)
        edit {
            it.copy(clips = it.clips.toMutableList().apply {
                removeAt(idx)
                add(idx, b)
                add(idx, a)
            })
        }
        selectedClipId = a.id
        selectedOverlayId = null
        return true
    }

    fun duplicateClip(id: Long) {
        val idx = project.clips.indexOfFirst { it.id == id }
        if (idx < 0) return
        val copy = project.clips[idx].copy(id = newId())
        edit { it.copy(clips = it.clips.toMutableList().apply { add(idx + 1, copy) }) }
        selectedClipId = copy.id
    }

    fun deleteClip(id: Long) {
        edit { it.copy(clips = it.clips.filter { c -> c.id != id }) }
    }

    // ---- Overlay (teks & gambar) ----
    fun addOverlay(o: Overlay) {
        edit { it.copy(overlays = it.overlays + o) }
        selectedClipId = null
        selectedOverlayId = o.id
    }

    fun updateOverlay(id: Long, live: Boolean = false, f: (Overlay) -> Overlay) {
        val g = { p: Project -> p.copy(overlays = p.overlays.map { if (it.id == id) f(it) else it }) }
        if (live) liveEdit(g) else edit(g)
    }

    fun deleteOverlay(id: Long) {
        edit { it.copy(overlays = it.overlays.filter { o -> o.id != id }) }
    }

    fun duplicateOverlay(id: Long) {
        val o = project.overlays.firstOrNull { it.id == id } ?: return
        val maxStart = (project.totalMs - o.durationMs).coerceAtLeast(0L)
        val copy = o.copy(id = newId(), startMs = (o.startMs + 400L).coerceAtMost(maxStart), y = (o.y - 0.15f).coerceIn(-1f, 1f))
        addOverlay(copy)
    }

    // ---- Musik & rasio ----
    fun updateMusic(live: Boolean = false, f: (MusicTrack) -> MusicTrack) {
        val g = { p: Project -> p.copy(music = p.music?.let(f)) }
        if (live) liveEdit(g) else edit(g)
    }

    fun setRatio(r: Ratio) {
        edit { it.copy(ratio = r) }
    }
}
