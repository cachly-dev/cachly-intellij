package dev.cachly.brain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * Eine Warteschlange fuer alle Projektfenster (24.12.2026). Ohne Sperre ging eine
 * Lektion verloren, die zwischen Kopie und Leeren in drainSnapshot dazukam, oder
 * es flog eine ConcurrentModificationException.
 */
class OfflineLessonQueueTest {

    @Test(timeout = 30_000)
    fun `mehrere Fenster schreiben und leeren zugleich, keine Lektion geht verloren`() {
        val queue = OfflineLessonQueue()
        val gesehen = ConcurrentHashMap.newKeySet<String>()
        val fehler = ConcurrentHashMap.newKeySet<String>()
        val los = CountDownLatch(1)
        val fenster = 4
        val je = 5_000
        fun lauf(f: () -> Unit) = thread {
            los.await()
            runCatching(f).onFailure { fehler.add(it.toString()) }
        }
        val schreiber = (0 until fenster).map { w ->
            lauf {
                for (i in 0 until je) {
                    // Unter der Obergrenze von 500 bleiben: dort faellt Altes mit Absicht heraus.
                    while (queue.pendingCount() > 400) Thread.yield()
                    queue.enqueue("$w:$i", "x")
                }
            }
        }
        val fertig = java.util.concurrent.atomic.AtomicBoolean(false)
        val leerer = (0 until 2).map {
            // Ein Wurf wird gezaehlt, das Leeren geht weiter: sonst warteten die Schreiber fuer immer.
            lauf {
                while (!fertig.get()) {
                    runCatching {
                        queue.drainSnapshot().forEach { l -> gesehen.add(l.topic) }
                        queue.getState()
                    }.onFailure { fehler.add(it.toString()) }
                }
            }
        }
        los.countDown()
        schreiber.forEach { it.join() }
        fertig.set(true)
        leerer.forEach { it.join() }
        queue.drainSnapshot().forEach { gesehen.add(it.topic) }

        assertEquals("Fehler: $fehler", 0, fehler.size)
        assertEquals(fenster * je, gesehen.size)
    }

    @Test
    fun `der gespeicherte Stand ist eine Kopie`() {
        val queue = OfflineLessonQueue()
        queue.enqueue("a", "1")
        val stand = queue.getState()
        queue.enqueue("b", "2")
        assertEquals(listOf("a"), stand.lessons.map { it.topic })
    }
}
