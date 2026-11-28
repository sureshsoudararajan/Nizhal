package com.nizhal.gallery.feature.deviceinfo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DeviceInfoViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `collects all diagnostic categories without restricted hardware identifiers`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = DeviceInfoViewModel(context, testDispatcher)

        val state = vm.uiState.first { !it.isLoading }
        assertFalse(state.isLoading)
        val ids = state.categories.map { it.id }.toSet()
        assertTrue("overview" in ids)
        assertTrue("android" in ids)
        assertTrue("memory" in ids)
        assertTrue("storage" in ids)
        assertTrue("display" in ids)
        assertTrue("battery" in ids)
        assertTrue("network" in ids)
        assertTrue("sensors" in ids)
        assertTrue("camera" in ids)
        assertTrue("graphics" in ids)
        assertTrue("app" in ids)

        val report = vm.buildFullReportText()
        assertTrue(report.contains("Nizhal Device Diagnostic Report"))
        assertFalse(report.contains("IMEI", ignoreCase = true))
        assertFalse(report.contains("MAC Address", ignoreCase = true))
    }
}
