package com.nizhal.gallery.feature.viewer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class VaultStreamDataSourceTest {

    @OptIn(UnstableApi::class)
    @Test
    fun `open throws IOException when authenticated vault reader fails to open`() {
        val ds = VaultStreamDataSource { null }
        val spec = DataSpec.Builder()
            .setUri(Uri.parse("vault://stream/1/tampered.mp4"))
            .setPosition(0L)
            .setLength(C.LENGTH_UNSET.toLong())
            .build()

        assertThrows(IOException::class.java) {
            ds.open(spec)
        }
        ds.close()
    }
}
