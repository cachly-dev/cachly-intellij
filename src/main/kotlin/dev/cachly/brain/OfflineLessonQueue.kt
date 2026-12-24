package dev.cachly.brain

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

/**
 * Persistent offline lesson queue — mirrors the VS Code extension's
 * cachly.offlineLessonQueue globalState store.
 *
 * When the Brain API is unreachable, lessons are enqueued here and
 * persisted in cachly-brain.xml (same file as CachlySettings).
 * The status bar widget drains the queue automatically on each
 * successful refresh cycle.
 *
 * Capped at 500 entries to prevent unbounded growth.
 *
 * One queue serves every open project window: each window refreshes on its own
 * thread, and lessons arrive from others. All access is synchronized; without it a
 * lesson added between the copy and the clear in [drainSnapshot] was lost.
 */
@State(name = "CachlyOfflineLessonQueue", storages = [Storage("cachly-brain.xml")])
class OfflineLessonQueue : PersistentStateComponent<OfflineLessonQueue.State> {

    data class PendingLesson(
        var topic: String = "",
        var whatWorked: String = "",
        var savedAt: Long = 0L,
        var source: String = "intellij",
    )

    data class State(
        var lessons: MutableList<PendingLesson> = mutableListOf(),
    )

    private var myState = State()

    /** A copy: the IDE writes it to disk while lessons may still arrive. */
    @Synchronized
    override fun getState(): State = State(myState.lessons.toMutableList())

    @Synchronized
    override fun loadState(state: State) { myState = state }

    @Synchronized
    fun enqueue(topic: String, whatWorked: String) {
        val entry = PendingLesson(topic = topic, whatWorked = whatWorked, savedAt = System.currentTimeMillis())
        myState.lessons.add(entry)
        // Cap at 500 to avoid unbounded growth
        if (myState.lessons.size > 500) {
            myState.lessons = myState.lessons.takeLast(500).toMutableList()
        }
    }

    @Synchronized
    fun pendingCount(): Int = myState.lessons.size

    /** Returns a snapshot and clears the queue atomically. */
    @Synchronized
    fun drainSnapshot(): List<PendingLesson> {
        val snap = myState.lessons.toList()
        myState.lessons.clear()
        return snap
    }

    /** Re-enqueues lessons that failed to sync (e.g. API still down). */
    @Synchronized
    fun requeue(lessons: List<PendingLesson>) {
        myState.lessons.addAll(0, lessons)
        if (myState.lessons.size > 500) {
            myState.lessons = myState.lessons.takeLast(500).toMutableList()
        }
    }

    companion object {
        /** Nur fuer Tests: ersetzt den Dienst der IDE. */
        internal var testInstanz: OfflineLessonQueue? = null

        fun getInstance(): OfflineLessonQueue =
            testInstanz ?: ApplicationManager.getApplication().getService(OfflineLessonQueue::class.java)
    }
}
