package com.yuklive.app.overlay

/**
 * Riwayat perubahan scene untuk Undo / Redo. Perubahan beruntun (menggeser, memutar slider) dihitung
 * sebagai satu langkah.
 */
class EditHistory(private val limit: Int = 50, private val groupMs: Long = 700) {
    private val undo = ArrayDeque<OverlayDocument>()
    private val redo = ArrayDeque<OverlayDocument>()
    private var lastEdit = Long.MIN_VALUE / 2

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()

    /** Catat keadaan [before] sebelum sebuah perubahan. */
    fun record(before: OverlayDocument, now: Long) {
        if (now - lastEdit > groupMs || undo.isEmpty()) {
            undo.addLast(before)
            if (undo.size > limit) undo.removeFirst()
        }
        lastEdit = now
        redo.clear()
    }

    fun undo(current: OverlayDocument): OverlayDocument? {
        val target = undo.removeLastOrNull() ?: return null
        redo.addLast(current)
        lastEdit = Long.MIN_VALUE / 2
        return merge(target, current)
    }

    fun redo(current: OverlayDocument): OverlayDocument? {
        val target = redo.removeLastOrNull() ?: return null
        undo.addLast(current)
        lastEdit = Long.MIN_VALUE / 2
        return merge(target, current)
    }

    fun clear() {
        undo.clear()
        redo.clear()
    }

    /** Scene yang sedang aktif dan skor pertandingan tidak ikut dimundurkan. */
    private fun merge(target: OverlayDocument, current: OverlayDocument): OverlayDocument {
        val scores = current.scenes.flatMap { it.layers + it.verticalLayers }
            .filter { it.type == LayerType.Scoreboard }.associate { it.id to (it.scoreA to it.scoreB) }
        fun fix(list: List<OverlayLayer>) = list.map { l -> scores[l.id]?.let { (a, b) -> l.copy(scoreA = a, scoreB = b) } ?: l }
        val active = current.activeScene.id
        return target.copy(
            scenes = target.scenes.map { it.copy(layers = fix(it.layers), verticalLayers = fix(it.verticalLayers)) },
            activeSceneId = if (target.scenes.any { it.id == active }) active else target.activeSceneId,
        )
    }
}
