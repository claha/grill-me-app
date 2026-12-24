package com.claha.grillme.speech

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAudioRecord

@RunWith(RobolectricTestRunner::class)
class AndroidMicrophoneTest {
    @Test
    fun readsWhatIsAvailable() {
        ShadowAudioRecord.setSourceProvider {
            object : ShadowAudioRecord.AudioRecordSource {
                override fun readInShortArray(data: ShortArray, offset: Int, size: Int, isBlocking: Boolean): Int {
                    check(!isBlocking)
                    data.fill(7, offset, offset + 100)
                    return 100
                }
            }
        }
        val block = ShortArray(BLOCK_SAMPLES)

        AndroidMicrophone.open().use { assertEquals(100, it.read(block, 40, 600)) }

        assertEquals(100, block.count { it == 7.toShort() })
        assertEquals(7.toShort(), block[40])
    }
}
