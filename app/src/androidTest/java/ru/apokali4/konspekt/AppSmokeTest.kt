package ru.apokali4.konspekt

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSmokeTest {

    @Test
    fun appLaunchesAndMainNavigationAndThemeSettingsWork() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("Launcher activity must be available", launchIntent)

        context.startActivity(
            launchIntent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )

        val device = UiDevice.getInstance(instrumentation)
        assertTrue(
            "Home navigation must appear after startup",
            device.wait(Until.hasObject(By.text("Главная")), 60_000)
        )
        assertTrue("App title must be visible", device.hasObject(By.text("КОНСПЕКТ")))
        assertTrue(
            "Home library content must load",
            device.wait(Until.hasObject(By.text("Твоя учебная библиотека")), 10_000)
        )

        device.findObject(By.text("Настройки")).click()
        assertTrue(
            "Settings screen must open",
            device.wait(Until.hasObject(By.text("Скопировать диагностические логи")), 10_000)
        )
        assertTrue("Theme selector must be visible", device.hasObject(By.text("Режим оформления")))

        device.findObject(By.text("Тёмная")).click()
        assertTrue("Theme settings must remain usable after switching theme", device.hasObject(By.text("Режим оформления")))

        device.findObject(By.text("Главная")).click()
        assertTrue(
            "App must return to the home screen",
            device.wait(Until.hasObject(By.text("Твоя учебная библиотека")), 10_000)
        )
    }
}
