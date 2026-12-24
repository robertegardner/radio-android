package io.rg2.radio.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsRadioSettingsTest {

    private class FakeSharedPreferences : SharedPreferences {
        private val data = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) data.clear()
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
    }

    @Test
    fun prefsRadioSettingsReturnsDefaultsUpdatesUrlsAndPersistsDuck() {
        val settings = PrefsRadioSettings(FakeSharedPreferences())
        assertEquals(RadioSettings.DEFAULT_BASE_URL, settings.baseUrl)
        assertEquals(RadioSettings.DEFAULT_SCANNER_BASE_URL, settings.scannerBaseUrl)
        assertEquals(RadioSettings.DEFAULT_WX_BASE_URL, settings.wxBaseUrl)
        assertEquals(RadioSettings.DEFAULT_STREAM_BASE_URL, settings.streamBaseUrl)
        assertFalse(settings.serverDuckEnabled)
        assertFalse(settings.serverDuckFlow.value)

        settings.updateUrls(
            baseUrl = "  https://r.example/  ",
            scannerBaseUrl = "https://s.example/",
            wxBaseUrl = "https://w.example/",
            streamBaseUrl = "https://i.example/",
        )
        assertEquals("https://r.example", settings.baseUrl)
        assertEquals("https://s.example", settings.scannerBaseUrl)
        assertEquals("https://w.example", settings.wxBaseUrl)
        assertEquals("https://i.example", settings.streamBaseUrl)

        // Blank values fall back to defaults
        settings.updateUrls(baseUrl = "   ", scannerBaseUrl = "", wxBaseUrl = "", streamBaseUrl = "")
        assertEquals(RadioSettings.DEFAULT_BASE_URL, settings.baseUrl)
        assertEquals(RadioSettings.DEFAULT_SCANNER_BASE_URL, settings.scannerBaseUrl)
        assertEquals(RadioSettings.DEFAULT_WX_BASE_URL, settings.wxBaseUrl)
        assertEquals(RadioSettings.DEFAULT_STREAM_BASE_URL, settings.streamBaseUrl)

        settings.setServerDuckEnabled(true)
        assertTrue(settings.serverDuckEnabled)
        assertTrue(settings.serverDuckFlow.value)
    }
}
