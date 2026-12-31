package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarDefaultsTest {
    @Test fun gregorianDefaultDoesNotOverwriteExplicitJalaliChoice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("aumakua_settings", 0)
        val previous = prefs.getString("calendar", null)
        try {
            prefs.edit().remove("calendar").commit()
            val settings = SettingsRepository(context)
            assertEquals(SettingsRepository.CalendarType.GREGORIAN, settings.calendarType)
            settings.calendarType = SettingsRepository.CalendarType.JALALI
            assertEquals(SettingsRepository.CalendarType.JALALI, SettingsRepository(context).calendarType)
        } finally {
            if (previous == null) prefs.edit().remove("calendar").commit()
            else prefs.edit().putString("calendar", previous).commit()
        }
    }
}
