package app.skywing.live

/**
 * Skydive-inspired incremental DOM/AX diff engine.
 * Sends only changed (~), added (+), and removed ID ranges instead of the full tree.
 * Also tracks picture revision so stale absolute-pixel clicks are rejected.
 */
data class UiNode(
    val id: Int,
    val role: String,
    val text: String,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
) {
    fun signature(): String = "$role|$text|$x,$y,${w}x$h"
}

data class StateDiff(
    val revision: Long,
    val frameWidth: Int,
    val frameHeight: Int,
    val added: List<UiNode>,
    val changed: List<UiNode>,
    val removedRanges: List<String>,
    val isFullSnapshot: Boolean
) {
    fun toCompactText(): String {
        val sb = StringBuilder()
        sb.append("rev=$revision frame=${frameWidth}x${frameHeight}")
        if (isFullSnapshot) sb.append(" [FULL]\n") else sb.append(" [DIFF]\n")
        for (n in added) {
            sb.append("+[${n.id}] ${n.role} \"${n.text}\" @${n.x},${n.y} ${n.w}x${n.h}\n")
        }
        for (n in changed) {
            sb.append("~[${n.id}] ${n.role} \"${n.text}\" @${n.x},${n.y} ${n.w}x${n.h}\n")
        }
        if (removedRanges.isNotEmpty()) {
            sb.append("-removed: ${removedRanges.joinToString(",")}\n")
        }
        return sb.toString().trim()
    }
}

class DomDiffEngine {
    private var lastNodes: Map<Int, UiNode> = emptyMap()
    private var revision: Long = 0

    var lastFrameWidth: Int = 1
        private set
    var lastFrameHeight: Int = 1
        private set

    fun currentRevision(): Long = revision

    fun computeDiff(newNodes: List<UiNode>, frameWidth: Int, frameHeight: Int): StateDiff {
        revision++
        lastFrameWidth = frameWidth.coerceAtLeast(1)
        lastFrameHeight = frameHeight.coerceAtLeast(1)

        val currentMap = newNodes.associateBy { it.id }
        val isFull = lastNodes.isEmpty()

        val added = mutableListOf<UiNode>()
        val changed = mutableListOf<UiNode>()

        for ((id, node) in currentMap) {
            val prev = lastNodes[id]
            if (prev == null) {
                added.add(node)
            } else if (prev.signature() != node.signature()) {
                changed.add(node)
            }
        }

        val removedIds = lastNodes.keys.filter { it !in currentMap }.sorted()
        val removedRanges = compressRanges(removedIds)

        lastNodes = currentMap
        return StateDiff(revision, lastFrameWidth, lastFrameHeight, added, changed, removedRanges, isFull)
    }

    fun isRevisionFresh(requestedRevision: Long): Boolean = requestedRevision == revision

    fun findNode(id: Int): UiNode? = lastNodes[id]

    fun reset() {
        lastNodes = emptyMap()
        revision = 0
    }

    private fun compressRanges(ids: List<Int>): List<String> {
        if (ids.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var start = ids[0]
        var prev = ids[0]
        for (i in 1 until ids.size) {
            val cur = ids[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                out.add(if (start == prev) "$start" else "$start-$prev")
                start = cur
                prev = cur
            }
        }
        out.add(if (start == prev) "$start" else "$start-$prev")
        return out
    }
}
