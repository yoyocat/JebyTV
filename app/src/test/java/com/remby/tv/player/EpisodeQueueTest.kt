package com.remby.tv.player

import com.remby.tv.api.model.BaseItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EpisodeQueueTest {

    private val episodes = listOf(
        BaseItem(id = "e1", name = "1", type = "Episode"),
        BaseItem(id = "e2", name = "2", type = "Episode"),
        BaseItem(id = "e3", name = "3", type = "Episode"),
    )

    @Test
    fun `next follows the server order`() {
        assertEquals("e2", EpisodeQueue.next(episodes, "e1")?.id)
        assertEquals("e3", EpisodeQueue.next(episodes, "e2")?.id)
    }

    @Test
    fun `last episode has no next`() {
        assertNull(EpisodeQueue.next(episodes, "e3"))
    }

    @Test
    fun `unknown current id has no next`() {
        assertNull(EpisodeQueue.next(episodes, "nope"))
        assertNull(EpisodeQueue.next(emptyList(), "e1"))
        assertNull(EpisodeQueue.next(episodes, ""))
    }
}
