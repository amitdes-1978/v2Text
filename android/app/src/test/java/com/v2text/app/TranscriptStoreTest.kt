package com.v2text.app

import com.v2text.app.core.Segment
import com.v2text.app.data.TranscriptStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranscriptStoreTest {
    @Test fun saveLoadUpdateRecent() {
        val store = TranscriptStore(RuntimeEnvironment.getApplication())
        store.recent().forEach { it.delete() }
        val segs = listOf(Segment(0, 2000, "हैलो, welcome."), Segment(2000, 5000, "આજે મીટિંગ છે."))
        val f = store.save("Talk 2 Dec", segs, null)
        val t = store.load(f)!!
        assertEquals("Talk 2 Dec", t.title); assertNull(t.summary); assertEquals(segs, t.segments)
        store.save("Talk 2 Dec", segs, "Summary text", f)          // update in place (adds the AI summary)
        assertEquals("Summary text", store.load(f)!!.summary)
        assertEquals(listOf(f), store.recent())
    }
}
