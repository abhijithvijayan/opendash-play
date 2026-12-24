package com.shilapi.xcertplay

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.drawable.ColorDrawable
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.shilapi.xcertplay.adb.LocalAdb
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.network.CarHotspotSettings
import com.shilapi.xcertplay.orchestration.WirelessHotspotMode
import com.shilapi.xcertplay.orchestration.CarPlayController
import com.shilapi.xcertplay.media.AndroidMediaSink
import com.shilapi.xcertplay.media.MediaAudioBuffer
import java.time.Duration
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "en-w600dp-h700dp")
class AdaptiveSettingsUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private var activity: DiPlayActivity? = null

    @Test
    @Config(sdk = [29], qualifiers = "ja-w320dp-h600dp", shadows = [HotspotSearchProbe::class])
    fun japaneseSettingsDoNotEllipsizeVisibleTextOnNarrowScreens() {
        verifySettingsDoNotEllipsizeVisibleText("アプリの言語")
    }

    @Test
    @Config(sdk = [29], qualifiers = "zh-rTW-w320dp-h600dp-xhdpi", shadows = [HotspotSearchProbe::class])
    fun traditionalChineseSettingsFitNarrowScreensWithLargeFonts() {
        RuntimeEnvironment.setFontScale(1.3f)
        AirPlayPersistence.saveAudioFocusEnabled(context, true)
        verifySettingsDoNotEllipsizeVisibleText("應用程式語言")
    }

    @Test
    @Config(sdk = [29], qualifiers = "zh-rTW-w1000dp-h700dp-xhdpi", shadows = [HotspotSearchProbe::class])
    fun traditionalChineseSettingsFitExpandedScreensWithLargeFonts() {
        RuntimeEnvironment.setFontScale(1.3f)
        AirPlayPersistence.saveAudioFocusEnabled(context, true)
        verifySettingsDoNotEllipsizeVisibleText("應用程式語言")
    }

    private fun verifySettingsDoNotEllipsizeVisibleText(languageLabel: String) {
        val screen = openSettings()
        assertEquals(languageLabel, screen.getString(R.string.language_app_language))

        fun verifyVisibleText() {
            layoutRoot(screen)
            for (view in texts(screen)) {
                if (view.visibility != View.VISIBLE) continue
                val lines = view.layout ?: continue
                for (line in 0 until lines.lineCount) {
                    assertEquals("Truncated localized label: ${view.text}", 0, lines.getEllipsisCount(line))
                }
            }
        }

        verifyVisibleText()
        for (category in SettingsCategory.entries.filter { it != SettingsCategory.OVERVIEW }) {
            ReflectionHelpers.callInstanceMethod<Unit>(
                screen, "openSettingsCategory",
                ReflectionHelpers.ClassParameter(SettingsCategory::class.java, category),
            )
            verifyVisibleText()
        }
    }

    @After fun tearDown() {
        activity?.finish()
        HotspotSearchProbe.finish()
        RuntimeEnvironment.setFontScale(1f)
        HotspotSearchProbe.result = LocalAdb.Access.READY
        AppAppearanceRuntime.resetForTest()
        context.getSharedPreferences("diplay", 0).edit().clear().commit()
        context.getSharedPreferences("xcertplay_airplay", 0).edit().clear().commit()
        context.getSharedPreferences("diplay_car_hotspot", 0).edit().clear().commit()
    }

    @Test fun compactSettingsOpenOnTheRidersOnePage() {
        val screen = openSettings()

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.settings_overview) })
        assertTrue(texts(screen).any { it.text.startsWith(screen.getString(R.string.carplay_size) + " · ") })
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.choose_iphone) })
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.reset_carplay_wi_fi) })
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.save_diagnostic_report) })
        val version = ReflectionHelpers.callInstanceMethod<String>(screen, "version")
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.settings_about_summary, version) })
        // Nothing a scooter cannot use, and no mode choice.
        for (gone in listOf(R.string.setup_guide, R.string.settings_quick_settings, R.string.connect_with_usb,
                R.string.default_connection_mode, R.string.settings_wheel_keys, R.string.car_button_in_carplay)) {
            assertFalse(screen.getString(gone), texts(screen).any { it.text == screen.getString(gone) })
        }
    }

    @Test fun savedLightAppearanceThemesTheSettingsCanvasAndSystemBars() {
        AirPlayPersistence.saveAppAppearance(context, AppAppearance.LIGHT)
        val screen = openSettings()
        val palette = ReflectionHelpers.getField<DiPlayPalette>(screen, "palette")
        val scroll = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")

        assertSame(DiPlayPalette.LIGHT, palette)
        assertEquals(DiPlayPalette.LIGHT.background, (scroll.background as ColorDrawable).color)
        assertEquals(
            DiPlayPalette.LIGHT.background,
            (screen.window.decorView.background as ColorDrawable).color,
        )
        assertEquals(DiPlayPalette.LIGHT.systemBar, screen.window.navigationBarColor)
    }

    @Test fun headerShortcutTogglesAppearanceAndReturnsFocusToItself() {
        val screen = openSettings()
        val switchToLight = screen.getString(R.string.settings_switch_to_light_appearance)
        val button = descendants(screen.window.decorView).single {
            it.contentDescription == switchToLight
        }
        assertEquals(Math.round(52 * screen.resources.displayMetrics.density), button.layoutParams.width)
        assertTrue(button.requestFocus())

        button.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        layoutRoot(screen)

        assertEquals(AppAppearance.LIGHT, AirPlayPersistence.loadAppAppearance(screen))
        assertSame(DiPlayPalette.LIGHT, ReflectionHelpers.getField<DiPlayPalette>(screen, "palette"))
        val replacement = descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_switch_to_dark_appearance)
        }
        assertTrue(replacement.isFocused)
    }

    @Test fun autoAppearanceRepaintsWhenTheCarPlayPolicyChanges() {
        AirPlayPersistence.saveAppAppearance(context, AppAppearance.AUTO)
        AirPlayPersistence.saveCarPlayNightMode(context, CarPlayNightMode.DAY)
        val screen = openSettings()
        assertSame(DiPlayPalette.LIGHT, ReflectionHelpers.getField<DiPlayPalette>(screen, "palette"))

        AirPlayPersistence.saveCarPlayNightMode(screen, CarPlayNightMode.NIGHT)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

        assertSame(DiPlayPalette.DARK, ReflectionHelpers.getField<DiPlayPalette>(screen, "palette"))
        val scroll = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")
        assertEquals(DiPlayPalette.DARK.background, (scroll.background as ColorDrawable).color)
    }

    @Test fun hostAppearancePublishedOffMainRepaintsOnMain() {
        AirPlayPersistence.saveAppAppearance(context, AppAppearance.AUTO)
        AirPlayPersistence.saveCarPlayNightMode(context, CarPlayNightMode.DAY)
        val screen = openSettings()
        assertSame(DiPlayPalette.LIGHT, ReflectionHelpers.getField<DiPlayPalette>(screen, "palette"))
        val owner = Any()
        val failure = AtomicReference<Throwable?>()

        val publisher = Thread {
            try {
                AppAppearanceRuntime.publishHost(owner, true)
            } catch (throwable: Throwable) {
                failure.set(throwable)
            }
        }
        publisher.start()
        publisher.join()

        assertNull(failure.get())
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(DiPlayPalette.DARK, ReflectionHelpers.getField<DiPlayPalette>(screen, "palette"))
        AppAppearanceRuntime.clearHost(owner)
    }

    @Test
    @Config(sdk = [29], qualifiers = "en-w500dp-h400dp")
    fun appearanceRepaintKeepsTheCurrentSettingsPageAndScrollPosition() {
        val screen = openSettings()
        descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(
                R.string.settings_open_category,
                screen.getString(R.string.settings_advanced),
            )
        }.performClick()
        layoutRoot(screen)
        val oldScroll = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")
        oldScroll.scrollTo(0, oldScroll.getChildAt(0).height)
        val previousY = oldScroll.scrollY
        assertTrue(previousY > 0)

        descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_switch_to_light_appearance)
        }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        layoutRoot(screen)

        assertEquals(SettingsCategory.ADVANCED, ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        assertEquals(previousY, ReflectionHelpers.getField<ScrollView>(screen, "rootScroll").scrollY)
    }

    @Test fun openDialogKeepsItsAppearanceAndEditsWhileTheScreenRepaints() {
        AirPlayPersistence.saveAppAppearance(context, AppAppearance.LIGHT)
        val screen = openSettings()
        // Search is an inline box now; any themed text dialog shows the same behaviour.
        DiPlayActivity::class.java.getDeclaredMethod("textInput", String::class.java, String::class.java,
            Boolean::class.javaPrimitiveType, Function1::class.java).apply { isAccessible = true }
            .invoke(screen, screen.getString(R.string.settings_search), "", false, { _: String -> })
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val input = descendants(dialog.window!!.decorView).filterIsInstance<EditText>().single()
        input.setText("display")
        val dialogAccent = dialog.context.theme.obtainStyledAttributes(
            intArrayOf(android.R.attr.colorAccent),
        ).let { attributes ->
            try {
                attributes.getColor(0, 0)
            } finally {
                attributes.recycle()
            }
        }

        AirPlayPersistence.saveAppAppearance(screen, AppAppearance.DARK)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "checkForAppearanceChange")

        assertTrue(dialog.isShowing)
        assertEquals("display", input.text.toString())
        assertEquals(DiPlayPalette.LIGHT.accent, dialogAccent)
        assertSame(DiPlayPalette.DARK, ReflectionHelpers.getField<DiPlayPalette>(screen, "palette"))
    }

    @Config(qualifiers = "en-w400dp-h700dp-port")
    @Test fun portraitIgnoresFullSettingsOverrideWithoutClearingPreference() {
        SettingsLayoutPreferences.saveForceFull(context, true)
        val screen = openSettings()
        assertFalse(SettingsLayoutPreferences.isActive(screen))
        assertFalse(ReflectionHelpers.callInstanceMethod<Boolean>(screen, "isExpandedSettingsLayout"))
        assertTrue(SettingsLayoutPreferences.forceFull(context))
    }

    @Test
    @Config(qualifiers = "en-w1000dp-h700dp-land")
    fun naturallyExpandedSettingsHideTheForceLayoutSwitch() {
        SettingsLayoutPreferences.saveForceFull(context, true)
        val screen = openSettings()
        ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
        assertFalse(descendants(screen.window.decorView).filterIsInstance<Switch>().any {
            it.contentDescription == screen.getString(R.string.settings_force_full_settings)
        })
    }

    @Test fun readinessAsksForAnIphoneBeforeWirelessCanConnect() {
        AirPlayPersistence.saveWirelessEnabled(context, true)
        val screen = openSettings()
        // Robolectric has no CarPlay authentication assets, which is a setup error of its own.
        ReflectionHelpers.setField(screen, "setupError", null)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.settings_choose_iphone_title) })
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.settings_choose_iphone_action) })
        assertFalse(texts(screen).any { it.text == screen.getString(R.string.ready) })
    }

    @Test fun chosenPhoneWithMissingManualHotspotOffersConnectionSetup() {
        AirPlayPersistence.saveWirelessEnabled(context, true)
        AirPlayPersistence.saveWirelessHotspotMode(context, WirelessHotspotMode.MANUAL)
        DiPlayPreferences.savePhone(context, "AA:BB:CC:DD:EE:FF", "My iPhone")
        val screen = openSettings()
        ReflectionHelpers.setField(screen, "setupError", null)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.setup_needs_attention) })
        assertFalse(texts(screen).any { it.text == screen.getString(R.string.ready) })
        texts(screen).single { it.text == screen.getString(R.string.open_connection_setup) }.performClick()
        assertEquals("connection", ReflectionHelpers.getField<String>(screen, "page"))
        screen.onBackPressedDispatcher.onBackPressed()
        assertEquals("settings", ReflectionHelpers.getField<String>(screen, "page"))
    }

    // #965: the CarPlay menu calls this switch HEVC (H.265), and search matches titles only.
    @Test fun searchFindsTheHevcSwitchByItsCodec() {
        val screen = openSettings()
        val index = ReflectionHelpers.callInstanceMethod<List<Any>>(screen, "buildSettingsSearchIndex")
        val results = ReflectionHelpers.callInstanceMethod<List<Any>>(screen, "searchSettings",
            ReflectionHelpers.ClassParameter(List::class.java, index),
            ReflectionHelpers.ClassParameter(String::class.java, "hevc"))
        val hevc = results.single {
            ReflectionHelpers.getField<String>(it, "title") == screen.getString(R.string.efficient_video)
        }

        ReflectionHelpers.callInstanceMethod<Unit>(screen, "openSearchResult",
            ReflectionHelpers.ClassParameter(hevc.javaClass, hevc))

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.efficient_video) })
    }

    @Test fun searchOpensTheCategoryThatOwnsTheSetting() {
        val screen = openSettings()
        val index = ReflectionHelpers.callInstanceMethod<List<Any>>(screen, "buildSettingsSearchIndex")
        val results = ReflectionHelpers.callInstanceMethod<List<Any>>(screen, "searchSettings",
            ReflectionHelpers.ClassParameter(List::class.java, index),
            ReflectionHelpers.ClassParameter(String::class.java, "FRAME rate"))
        val frameRate = results.single {
            ReflectionHelpers.getField<String>(it, "title") == screen.getString(R.string.frame_rate)
        }

        ReflectionHelpers.callInstanceMethod<Unit>(screen, "openSearchResult",
            ReflectionHelpers.ClassParameter(frameRate.javaClass, frameRate))

        assertEquals(SettingsCategory.ADVANCED, ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        assertTrue(texts(screen).any { it.text.startsWith(screen.getString(R.string.frame_rate) + " · ") })
    }

    @Test fun searchFindsASliderAndOpensItsCategory() {
        val screen = openSettings()
        val index = ReflectionHelpers.callInstanceMethod<List<Any>>(screen, "buildSettingsSearchIndex")
        val results = ReflectionHelpers.callInstanceMethod<List<Any>>(screen, "searchSettings",
            ReflectionHelpers.ClassParameter(List::class.java, index),
            ReflectionHelpers.ClassParameter(String::class.java, "guidance volume"))
        val title = screen.getString(R.string.settings_navigation_attenuation)
        val slider = results.single { ReflectionHelpers.getField<String>(it, "title") == title }

        ReflectionHelpers.callInstanceMethod<Unit>(screen, "openSearchResult",
            ReflectionHelpers.ClassParameter(slider.javaClass, slider))

        assertEquals(SettingsCategory.ADVANCED, ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        assertTrue(texts(screen).any { it.text.toString() == title })
    }

    // Android 7.1 and 9 too: the result list once called a PopupWindow method that Android 10 added.
    @Test
    @Config(sdk = [25, 28, 29])
    fun headerSearchBoxListsMatchesAsYouTypeAndOpensTheChosenSetting() {
        val screen = openSettings()
        fun box() = descendants(screen.window.decorView).filterIsInstance<EditText>()
            .single { it.contentDescription == screen.getString(R.string.settings_search) }
        assertTrue(descendants(screen.window.decorView).none { it is EditText })
        descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_search)
        }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(box().hasFocus())

        val editor = box()
        box().setText("FRAME rate")
        shadowOf(Looper.getMainLooper()).idle()

        // Typing and clearing a query must keep the keyboard's original editor.
        assertSame(editor, box())
        box().setText("")
        shadowOf(Looper.getMainLooper()).idle()
        box().setText("FRAME rate")
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(editor, box())
        assertEquals("FRAME rate", box().text.toString())
        assertTrue(box().hasFocus())
        val popup = ReflectionHelpers.getField<PopupWindow>(screen, "settingsSearchPopup")
        assertTrue(popup.isShowing)
        // The list's position is worked out in screen coordinates, so it is laid out in the screen.
        assertTrue(ReflectionHelpers.getField<Boolean>(popup, "mLayoutInScreen"))
        val row = descendants(popup.contentView).first {
            it.isClickable && it.contentDescription?.startsWith(screen.getString(R.string.frame_rate) + ", ") == true
        }
        row.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(popup.isShowing)
        assertEquals(SettingsCategory.ADVANCED, ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        assertTrue(texts(screen).any { it.text.startsWith(screen.getString(R.string.frame_rate) + " · ") })
        assertTrue(descendants(screen.window.decorView).none { it is EditText })
    }

    @Test fun searchFindsTheCarPlaySizeRow() {
        val screen = openSettings()
        descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_search)
        }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        descendants(screen.window.decorView).filterIsInstance<EditText>()
            .single { it.contentDescription == screen.getString(R.string.settings_search) }
            .setText(screen.getString(R.string.carplay_size))
        shadowOf(Looper.getMainLooper()).idle()
        val popup = ReflectionHelpers.getField<PopupWindow>(screen, "settingsSearchPopup")
        assertTrue(descendants(popup.contentView).any {
            it.isClickable && it.contentDescription?.startsWith(screen.getString(R.string.carplay_size) + ", ") == true
        })
    }

    @Test fun backClosesAnOpenSearchBeforeLeavingSettings() {
        val screen = openSettings()
        fun box() = descendants(screen.window.decorView).filterIsInstance<EditText>()
            .single { it.contentDescription == screen.getString(R.string.settings_search) }
        descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_search)
        }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        box().setText("no such setting zz")
        shadowOf(Looper.getMainLooper()).idle()
        val popup = ReflectionHelpers.getField<PopupWindow>(screen, "settingsSearchPopup")
        assertTrue(descendants(popup.contentView).filterIsInstance<TextView>()
            .any { it.text == screen.getString(R.string.settings_search_empty) })

        screen.onBackPressedDispatcher.onBackPressed()

        assertEquals("settings", ReflectionHelpers.getField<String>(screen, "page"))
        assertFalse(popup.isShowing)
        assertTrue(descendants(screen.window.decorView).none { it is EditText })
        screen.onBackPressedDispatcher.onBackPressed()
        assertEquals("home", ReflectionHelpers.getField<String>(screen, "page"))
    }

    @Test fun rebuiltSearchFieldsDoNotLeaveLayoutListenersOnTheWindow() {
        val screen = openSettings()
        descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_search)
        }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        fun globalLayoutListeners(): Int {
            val listeners = ReflectionHelpers.getField<Any?>(screen.window.decorView.viewTreeObserver, "mOnGlobalLayoutListeners")
                ?: return 0
            return ReflectionHelpers.callInstanceMethod<Int>(listeners, "size")
        }
        val before = globalLayoutListeners()
        repeat(5) {
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(descendants(screen.window.decorView).any { it is EditText })
        assertEquals(before, globalLayoutListeners())
    }

    @Test
    @Config(qualifiers = "en-w900dp-h600dp-land")
    fun backCollapsesAnEmptySearchAndFullLayoutKeepsItsExistingLabel() {
        val screen = openSettings()
        val button = descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_search)
        }
        assertTrue(button is android.widget.Button)
        assertEquals(screen.getString(R.string.settings_search_hint), (button as TextView).text.toString())
        button.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(descendants(screen.window.decorView).any { it is EditText && it.hasFocus() })
        screen.onBackPressedDispatcher.onBackPressed()
        assertEquals("settings", ReflectionHelpers.getField<String>(screen, "page"))
        assertTrue(descendants(screen.window.decorView).none { it is EditText })
        assertTrue(descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_search)
        }.hasFocus())
    }

    @Test
    @Config(qualifiers = "en-w500dp-h400dp-land")
    fun compactSearchUsesAnIconTheSameSizeAsAppearanceAndCollapsesAfterBack() {
        val screen = openSettings()
        fun search() = descendants(screen.window.decorView).single {
            it.contentDescription == screen.getString(R.string.settings_search)
        }
        val appearance = descendants(screen.window.decorView).single { it.tag == "app_appearance_button" }
        assertTrue(search() is android.widget.ImageButton)
        assertEquals(appearance.layoutParams.width, search().layoutParams.width)
        assertEquals(appearance.layoutParams.height, search().layoutParams.height)
        search().performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(search() is EditText)
        screen.onBackPressedDispatcher.onBackPressed()
        assertTrue(search() is android.widget.ImageButton)
        assertEquals("settings", ReflectionHelpers.getField<String>(screen, "page"))
    }

    @Test fun cardControlsShareOneMinimumHeightAndGap() {
        val screen = openSettings()
        descendants(screen.window.decorView)
            .first { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) }
            .performClick()
        val density = screen.resources.displayMetrics.density
        fun dp(value: Int) = Math.round(value * density)
        val scroll = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")

        val buttons = descendants(scroll).filterIsInstance<android.widget.Button>()
            .filter { it !is Switch && (it.parent as? LinearLayout)?.orientation == LinearLayout.VERTICAL }
            .toList()

        assertTrue(buttons.size >= 4)
        buttons.forEach { button ->
            val lp = button.layoutParams as LinearLayout.LayoutParams
            assertEquals(button.text.toString(), ViewGroup.LayoutParams.WRAP_CONTENT, lp.height)
            assertEquals(button.text.toString(), dp(60), button.minHeight)
            assertEquals(button.text.toString(), 0, lp.topMargin)
            assertTrue(button.text.toString(), lp.bottomMargin in setOf(0, dp(6), dp(12)))
        }
        val page = scroll.getChildAt(0)
        assertFalse(descendants(scroll).any { it.tag == "spacer" && it.parent !== page })
    }

    @Test fun searchNamesOpenTheirOwnCategoryNotACardThatLinksToIt() {
        val screen = openSettings()
        val index = ReflectionHelpers.callInstanceMethod<List<Any>>(screen, "buildSettingsSearchIndex")
        val advanced = index.single { ReflectionHelpers.getField<String>(it, "title") == screen.getString(R.string.settings_advanced) }

        assertEquals(SettingsCategory.ADVANCED, ReflectionHelpers.getField<SettingsCategory>(advanced, "category"))
    }

    @Test fun aRowBeforeAButtonKeepsTheGap() {
        val screen = openSettings()
        descendants(screen.window.decorView)
            .first { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) }
            .performClick()
        // The Wi-Fi Direct line in Advanced → Connection: a text row followed by its buttons.
        val description = texts(screen).single { it.text == screen.getString(R.string.settings_hotspot_fallback_description) }
        val card = description.parent as LinearLayout
        val button = card.getChildAt(card.indexOfChild(description) + 1)
        assertTrue(button is android.widget.Button)
        assertTrue((button.layoutParams as LinearLayout.LayoutParams).topMargin > 0 ||
            (description.layoutParams as LinearLayout.LayoutParams).bottomMargin > 0)
    }

    @Test fun tappingAToggleRowChangesTheSetting() {
        AirPlayPersistence.saveHideTopBar(context, false)
        val screen = openSettings()
        descendants(screen.window.decorView)
            .first { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) }
            .performClick()
        val statusBar = descendants(screen.window.decorView).filterIsInstance<Switch>()
            .single { it.contentDescription == screen.getString(R.string.hide_the_status_bar) }

        (statusBar.parent as View).performClick()

        assertTrue(statusBar.isChecked)
        assertTrue(AirPlayPersistence.loadHideTopBar(context))
    }

    @Test fun compactDetailReturnsToOverviewBeforeLeavingSettings() {
        val screen = openSettings()
        descendants(screen.window.decorView)
            .single { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) }
            .performClick()
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.display_and_performance) })

        screen.onBackPressedDispatcher.onBackPressed()

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.reset_carplay_wi_fi) })
    }

    @Test fun openingACompactCategoryAlwaysStartsAtTheTop() {
        val screen = openSettings()
        val firstScroll = descendants(screen.window.decorView).filterIsInstance<ScrollView>().single()
        firstScroll.measure(
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY),
        )
        firstScroll.layout(0, 0, 600, 700)
        firstScroll.scrollTo(0, 400)
        assertTrue(firstScroll.scrollY > 0)

        descendants(screen.window.decorView)
            .single { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) }
            .performClick()

        val detailScroll = descendants(screen.window.decorView).filterIsInstance<ScrollView>().single()
        assertEquals(0, detailScroll.scrollY)
    }

    @Test fun systemBackFromConnectionSetupReturnsToConnectionSettings() {
        val screen = openConnectionSetupFromSettings()

        screen.onBackPressedDispatcher.onBackPressed()

        assertEquals("settings", ReflectionHelpers.getField<String>(screen, "page"))
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.connection_setup) })
        assertFalse(texts(screen).any { it.text == screen.getString(R.string.settings_quick_settings) })
    }

    @Test fun toolbarBackFromConnectionSetupReturnsToConnectionSettings() {
        val screen = openConnectionSetupFromSettings()

        texts(screen).single { it.text == screen.getString(R.string.back) }.performClick()

        assertEquals("settings", ReflectionHelpers.getField<String>(screen, "page"))
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.connection_setup) })
    }

    @Test fun connectionSetupOpenedDirectlyStillReturnsHome() {
        val screen = Robolectric.buildActivity(
            DiPlayActivity::class.java,
            Intent(context, DiPlayActivity::class.java).putExtra("page", "connection"),
        ).setup().get().also { activity = it }

        screen.onBackPressedDispatcher.onBackPressed()

        assertEquals("home", ReflectionHelpers.getField<String>(screen, "page"))
    }

    @Test fun advancedHoldsEverythingButTheRidersPageAndNoCarCards() {
        val screen = openSettings()
        descendants(screen.window.decorView)
            .single { candidate ->
                candidate.contentDescription == screen.getString(
                    R.string.settings_open_category,
                    screen.getString(R.string.settings_advanced),
                ) && descendants(candidate).filterIsInstance<TextView>().count() == 2
            }
            .performClick()

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.settings_advanced_caution_title) })
        for (shown in listOf(R.string.connection_setup, R.string.display_and_performance, R.string.audio_routing,
                R.string.settings_advanced_media, R.string.diagnostics, R.string.settings_permissions,
                R.string.language_section_title)) {
            assertTrue(screen.getString(shown), texts(screen).any { it.text == screen.getString(shown) })
        }
        for (gone in listOf(R.string.carplay_map_on_instrument_cluster_experimental, R.string.advanced_vehicle_data,
                R.string.location, R.string.settings_wheel_keys, R.string.settings_ambient_title,
                R.string.car_button_in_carplay, R.string.settings_experimental_display, R.string.right_hand_drive,
                R.string.settings_usb_connection, R.string.usb_auto_confirm_title, R.string.mfi_certificate_signing_target)) {
            assertFalse(screen.getString(gone), texts(screen).any { it.text == screen.getString(gone) })
        }
    }

    @Test fun displayOpensPictureAdjustments() {
        val screen = openSettings()
        descendants(screen.window.decorView)
            .single { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) }
            .performClick()

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.picture_adjustments) })
    }

    @Test
    @Config(shadows = [HotspotSearchProbe::class])
    fun settingsLiveWhereRidersLookForThem() {
        val screen = openSettings()
        fun text(id: Int) = screen.getString(id)
        val overview = texts(screen).map { it.text }.toList()
        descendants(screen.window.decorView).first { candidate ->
            candidate.contentDescription == screen.getString(R.string.settings_open_category, text(R.string.settings_advanced))
        }.performClick()
        val advanced = texts(screen).map { it.text }.toList()

        // The rider's page: size, the iPhone, the Wi-Fi reset and the report. Nothing else is set there.
        assertTrue(overview.any { it.startsWith(text(R.string.carplay_size) + " · ") })
        assertFalse(advanced.any { it.startsWith(text(R.string.carplay_size) + " · ") })
        listOf(R.string.reset_carplay_wi_fi, R.string.save_diagnostic_report).forEach {
            assertTrue(text(it), text(it) in overview)
            assertFalse(text(it), text(it) in advanced)
        }
        // Everything else is under Advanced, once.
        assertTrue(advanced.any { it.startsWith(text(R.string.carplay_dock)) })
        assertTrue(text(R.string.settings_ask_which_iphone) in advanced)
        assertTrue(advanced.any { it.startsWith(text(R.string.settings_navigation_attenuation)) })
        assertTrue(advanced.any { it.startsWith(text(R.string.settings_call_attenuation)) })
        assertTrue(advanced.any { it.startsWith(text(R.string.settings_music_buffer_wireless)) })
        assertFalse(advanced.any { it.startsWith(text(R.string.settings_music_buffer_wired)) })
        assertTrue(advanced.any { it.startsWith(text(R.string.settings_app_appearance)) })
        listOf(R.string.main_buffered_audio, R.string.settings_car_bluetooth_audio, R.string.efficient_video,
            R.string.smooth_video, R.string.settings_direct_video_output, R.string.settings_weak_device_mode,
            R.string.settings_low_latency_decoder, R.string.call_echo_cancellation, R.string.call_voice_filter,
            R.string.settings_disable_media_key_audio_focus, R.string.contrib_audio_home_toggle_audio_focus,
            R.string.settings_wireless_performance, R.string.app_permissions).forEach {
            assertTrue(text(it), text(it) in advanced)
            assertFalse(text(it), text(it) in overview)
        }
        // Car-only controls and the USB route are not offered on a scooter.
        listOf(R.string.right_hand_drive, R.string.car_button_in_carplay, R.string.wheel_siri_key,
            R.string.settings_wheel_keys, R.string.settings_navigation_wheel_volume, R.string.settings_ambient_title,
            R.string.side_panel, R.string.split_screen_areas, R.string.carplay_rotation,
            R.string.settings_declare_automatic_appearance, R.string.settings_display_transitions,
            R.string.settings_bluetooth_auto_on, R.string.usb_auto_confirm_title, R.string.settings_car_bluetooth_music_focus,
            R.string.settings_permission_grant_adb).forEach {
            assertFalse(text(it), text(it) in advanced)
            assertFalse(text(it), text(it) in overview)
        }
        assertFalse(advanced.any { it.startsWith(text(R.string.settings_usb_charging)) })
    }

    @Test fun navigationAttenuationSliderSavesAndUpdatesActiveAudioWithoutReconnect() {
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        val sink = mock(AndroidMediaSink::class.java)
        var disconnects = 0
        CarPlayBackgroundSession.store(session, sink, 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { disconnects++ }
        CarPlayBackgroundSession.active = true
        try {
            PendingReconnect.clear()
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            val slider = descendants(screen.window.decorView).filterIsInstance<SeekBar>()
                .single { it.contentDescription?.startsWith(screen.getString(R.string.settings_navigation_attenuation)) == true }
            assertEquals(20, slider.max)
            assertEquals(20, slider.progress)
            val listener = SeekBar::class.java.getDeclaredField("mOnSeekBarChangeListener")
                .apply { isAccessible = true }.get(slider) as SeekBar.OnSeekBarChangeListener
            slider.progress = 7
            listener.onProgressChanged(slider, 7, true)
            assertEquals(-13, AirPlayPersistence.loadNavigationAudioAttenuationDb(context))
            verify(sink).setNavigationAttenuationDb(-13)
            assertEquals(0, AirPlayPersistence.loadCallAudioAttenuationDb(context))
            assertFalse(PendingReconnect.isPending(session))
            assertEquals(0, disconnects)
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
        } finally {
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test fun callVoiceLevelSliderDefaultsToZeroSavesAndUpdatesActiveCallsWithoutReconnect() {
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        val sink = mock(AndroidMediaSink::class.java)
        var disconnects = 0
        CarPlayBackgroundSession.store(session, sink, 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { disconnects++ }
        CarPlayBackgroundSession.active = true
        try {
            PendingReconnect.clear()
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            val slider = descendants(screen.window.decorView).filterIsInstance<SeekBar>()
                .single { it.contentDescription?.startsWith(screen.getString(R.string.settings_call_attenuation)) == true }
            assertEquals(20, slider.max)
            assertEquals(20, slider.progress)
            val listener = SeekBar::class.java.getDeclaredField("mOnSeekBarChangeListener")
                .apply { isAccessible = true }.get(slider) as SeekBar.OnSeekBarChangeListener
            slider.progress = 2
            listener.onProgressChanged(slider, 2, true)
            assertEquals(-18, AirPlayPersistence.loadCallAudioAttenuationDb(context))
            verify(sink).setCallAttenuationDb(-18)
            assertEquals(0, AirPlayPersistence.loadNavigationAudioAttenuationDb(context))
            assertFalse(AirPlayPersistence.loadCallVoiceFilter(context))
            assertFalse(PendingReconnect.isPending(session))
            assertEquals(0, disconnects)
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
        } finally {
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test @Config(sdk = [29], qualifiers = "ja-w320dp-h600dp")
    fun navigationSliderScreenshotCompactJapaneseLargeFont() = captureNavigationSlider("compact-ja", 1.3f)

    @Test @Config(sdk = [29], qualifiers = "en-w1000dp-h700dp")
    fun navigationSliderScreenshotExpandedLargeFont() = captureNavigationSlider("expanded-en", 1.3f)

    @Test @Config(sdk = [29], qualifiers = "ar-ldrtl-w320dp-h600dp")
    fun navigationSliderScreenshotCompactArabicRtlLargeFont() = captureNavigationSlider("compact-ar-rtl", 1.3f)

    private fun captureNavigationSlider(name: String, fontScale: Float) {
        RuntimeEnvironment.setFontScale(fontScale)
        val screen = openSettings()
        ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
        layoutRoot(screen)
        val slider = descendants(screen.window.decorView).filterIsInstance<SeekBar>()
            .single { it.contentDescription?.startsWith(screen.getString(R.string.settings_navigation_attenuation)) == true }
        slider.requestRectangleOnScreen(Rect(0, 0, slider.width, slider.height), true)
        layoutRoot(screen)
        val rectangle = Rect()
        assertTrue("Navigation volume slider should be visible", slider.getGlobalVisibleRect(rectangle))
        assertTrue(rectangle.height() >= slider.height / 2)
        val root = screen.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        try {
            root.draw(Canvas(bitmap))
            val output = Paths.get("build/reports/navigation-audio-ui/$name.png")
            Files.createDirectories(output.parent)
            Files.newOutputStream(output).use { stream ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    @Config(sdk = [28, 33])
    fun experimentalCallProcessingIsOptInAndMarksTheActiveSessionForReconnect() {
        assertFalse(AirPlayPersistence.loadCallEchoCancellation(context))
        assertFalse(AirPlayPersistence.loadCallVoiceFilter(context))
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { stops++ }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            listOf(R.string.call_echo_cancellation, R.string.call_voice_filter).forEach { title ->
                PendingReconnect.clear()
                ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
                val setting = descendants(screen.window.decorView).filterIsInstance<Switch>()
                    .single { it.contentDescription == screen.getString(title) }
                assertFalse(setting.isChecked)
                setting.performClick()

                assertTrue(PendingReconnect.isPending(session))
                assertEquals(View.VISIBLE, ReflectionHelpers.getField<View>(screen, "reconnectBar").visibility)
                assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
                assertEquals(0, stops)
                assertEquals(null, shadowOf(screen).nextStartedActivity)
            }
            assertTrue(AirPlayPersistence.loadCallEchoCancellation(context))
            assertTrue(AirPlayPersistence.loadCallVoiceFilter(context))
        } finally {
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    // #1426: the limits have not run on a car over USB yet, so they are off until a driver opts in.
    @Test fun connectionLimitsAreAnAdvancedOptInForTheNextConnection() {
        assertFalse(AirPlayPersistence.loadLimitControlConnections(context))
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { stops++ }
        CarPlayBackgroundSession.active = true
        try {
            val title = screen.getString(R.string.settings_limit_control_connections)
            assertTrue(title, title.endsWith(" (experimental)"))
            fun switches(category: SettingsCategory): List<Switch> {
                ReflectionHelpers.setField(screen, "settingsCategory", category)
                ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
                return descendants(screen.window.decorView).filterIsInstance<Switch>()
                    .filter { it.contentDescription == title }.toList()
            }
            for (category in SettingsCategory.entries.filter { it != SettingsCategory.ADVANCED }) {
                assertEquals(category.name, 0, switches(category).size)
            }
            PendingReconnect.clear()
            val setting = switches(SettingsCategory.ADVANCED).single()
            assertFalse(setting.isChecked)
            assertTrue(texts(screen).any { it.text.toString() == screen.getString(R.string.settings_experimental_connection) })
            setting.performClick()

            assertTrue(AirPlayPersistence.loadLimitControlConnections(context))
            assertTrue(PendingReconnect.isPending(session))
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
            assertEquals(0, stops)
        } finally {
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [28, 33])
    fun advancedMediaChangesWaitForReconnectConsent() {
        val settings = listOf(
            R.string.smooth_video to { AirPlayPersistence.loadSmoothVideo(context) },
            R.string.settings_direct_video_output to { AirPlayPersistence.loadDirectVideoOutput(context) },
            R.string.main_buffered_audio to { AirPlayPersistence.loadMainBufferedAudio(context) },
        )
        val original = settings.map { it.second() }
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { stops++ }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            settings.forEach { (title, load) ->
                PendingReconnect.clear()
                ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
                val setting = descendants(screen.window.decorView).filterIsInstance<Switch>()
                    .single { it.contentDescription == screen.getString(title) }
                val previous = load()
                setting.performClick()
                assertEquals(!previous, load())
                assertTrue(PendingReconnect.isPending(session))
                assertEquals(View.VISIBLE, ReflectionHelpers.getField<View>(screen, "reconnectBar").visibility)
                assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
                assertEquals(0, stops)
                assertNull(shadowOf(screen).nextStartedActivity)
            }
        } finally {
            AirPlayPersistence.saveSmoothVideo(context, original[0])
            AirPlayPersistence.saveDirectVideoOutput(context, original[1])
            AirPlayPersistence.saveMainBufferedAudio(context, original[2])
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    fun weakHeadUnitModeSwitchAppliesAndRestoresItsThreeSettings() {
        val resolution = AirPlayPersistence.loadDisplayScalePercent(context)
        val directVideoOutput = AirPlayPersistence.loadDirectVideoOutput(context)
        val musicBuffer = AirPlayPersistence.loadMediaBufferMillis(context, wireless = true)
        AirPlayPersistence.saveDisplayScalePercent(context, 110)
        AirPlayPersistence.saveDirectVideoOutput(context, false)
        AirPlayPersistence.saveMediaBufferMillis(context, wireless = true, 500)
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { stops++ }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            fun switch(title: Int) = descendants(screen.window.decorView).filterIsInstance<Switch>()
                .single { it.contentDescription == screen.getString(title) }
            fun assertWaitsForReconnectConsent() {
                assertTrue(PendingReconnect.isPending(session))
                assertEquals(View.VISIBLE, ReflectionHelpers.getField<View>(screen, "reconnectBar").visibility)
                assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
                assertEquals(0, stops)
            }
            PendingReconnect.clear()
            assertFalse(switch(R.string.settings_weak_device_mode).isChecked)
            assertFalse(switch(R.string.settings_direct_video_output).isChecked)

            switch(R.string.settings_weak_device_mode).performClick()

            assertTrue(AirPlayPersistence.loadWeakDeviceMode(context))
            assertEquals(75, AirPlayPersistence.loadDisplayScalePercent(context))
            assertTrue(AirPlayPersistence.loadDirectVideoOutput(context))
            assertEquals(MediaAudioBuffer.MOST_STABLE_MILLIS, AirPlayPersistence.loadMediaBufferMillis(context, wireless = true))
            // The card is drawn again, so the Direct video output row above shows what the mode saved.
            assertTrue(switch(R.string.settings_weak_device_mode).isChecked)
            assertTrue(switch(R.string.settings_direct_video_output).isChecked)
            assertWaitsForReconnectConsent()

            PendingReconnect.clear()
            switch(R.string.settings_weak_device_mode).performClick()

            assertFalse(AirPlayPersistence.loadWeakDeviceMode(context))
            assertEquals(110, AirPlayPersistence.loadDisplayScalePercent(context))
            assertFalse(AirPlayPersistence.loadDirectVideoOutput(context))
            assertEquals(500, AirPlayPersistence.loadMediaBufferMillis(context, wireless = true))
            assertFalse(switch(R.string.settings_weak_device_mode).isChecked)
            assertFalse(switch(R.string.settings_direct_video_output).isChecked)
            assertWaitsForReconnectConsent()
        } finally {
            AirPlayPersistence.saveWeakDeviceMode(context, false)
            AirPlayPersistence.clearWeakDevicePrevious(context)
            AirPlayPersistence.saveDisplayScalePercent(context, resolution)
            AirPlayPersistence.saveDirectVideoOutput(context, directVideoOutput)
            AirPlayPersistence.saveMediaBufferMillis(context, wireless = true, musicBuffer)
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [28, 33])
    fun bluetoothAudioWaitsForExplicitReconnectConsent() {
        val before = AirPlayPersistence.loadCarBluetoothAudio(context)
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { stops++ }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            descendants(screen.window.decorView).filterIsInstance<Switch>()
                .single { it.contentDescription == screen.getString(R.string.settings_car_bluetooth_audio) }
                .performClick()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertEquals(screen.getString(R.string.apply_and_reconnect), dialog.getButton(AlertDialog.BUTTON_POSITIVE).text)
            assertEquals(before, AirPlayPersistence.loadCarBluetoothAudio(context))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(before, AirPlayPersistence.loadCarBluetoothAudio(context))
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
            assertEquals(0, stops)
        } finally {
            AirPlayPersistence.saveCarBluetoothAudio(context, before)
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [28, 33])
    fun bluetoothAudioAppliesOnlyAfterReconnectConsent() {
        val before = AirPlayPersistence.loadCarBluetoothAudio(context)
        val previousWireless = AirPlayPersistence.loadWirelessEnabled(context)
        val screen = openSettings()
        val appPrefs = context.getSharedPreferences("diplay", Context.MODE_PRIVATE)
        val previousNotificationAsked = appPrefs.getBoolean("notification_asked", false)
        appPrefs.edit().putBoolean("notification_asked", true).commit()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        DiPlayPreferences.savePhone(context, "00:11:22:33:44:55", "Test iPhone")
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { complete ->
                stops++
                CarPlayBackgroundSession.clear(session)
                complete()
            }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            val setting = descendants(screen.window.decorView).filterIsInstance<Switch>()
                .single { it.contentDescription == screen.getString(R.string.settings_car_bluetooth_audio) }
            assertEquals(before, setting.isChecked)
            setting.performClick()
            assertEquals(!before, setting.isChecked)
            assertEquals(before, AirPlayPersistence.loadCarBluetoothAudio(context))
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertEquals(screen.getString(R.string.apply_and_reconnect), dialog.getButton(AlertDialog.BUTTON_POSITIVE).text)
            ReflectionHelpers.setField(screen, "setupError", null)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(!before, AirPlayPersistence.loadCarBluetoothAudio(context))
            assertEquals(1, stops)
        } finally {
            AirPlayPersistence.saveWirelessEnabled(context, previousWireless)
            AirPlayPersistence.saveCarBluetoothAudio(context, before)
            appPrefs.edit().putBoolean("notification_asked", previousNotificationAsked).commit()
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [28, 33])
    fun bluetoothAudioKeepsReconnectPendingWhenSetupBlocksIt() {
        val before = AirPlayPersistence.loadCarBluetoothAudio(context)
        val previousWireless = AirPlayPersistence.loadWirelessEnabled(context)
        val screen = openSettings()
        val appPrefs = context.getSharedPreferences("diplay", Context.MODE_PRIVATE)
        val previousNotificationAsked = appPrefs.getBoolean("notification_asked", false)
        appPrefs.edit().putBoolean("notification_asked", true).commit()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        DiPlayPreferences.savePhone(context, "00:11:22:33:44:55", "Test iPhone")
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { complete ->
                stops++
                CarPlayBackgroundSession.clear(session)
                complete()
            }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            ReflectionHelpers.setField(screen, "setupError", "Setup is incomplete")
            descendants(screen.window.decorView).filterIsInstance<Switch>()
                .single { it.contentDescription == screen.getString(R.string.settings_car_bluetooth_audio) }
                .performClick()
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(!before, AirPlayPersistence.loadCarBluetoothAudio(context))
            assertTrue(PendingReconnect.isPending(session))
            val reconnectBar = ReflectionHelpers.getField<View>(screen, "reconnectBar")
            assertEquals(View.VISIBLE, reconnectBar.visibility)
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
            assertEquals(0, stops)

            ReflectionHelpers.setField(screen, "setupError", null)
            descendants(reconnectBar).filterIsInstance<TextView>()
                .single { it.text == screen.getString(R.string.settings_reconnect_now) }
                .performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, stops)
            assertNull(CarPlayBackgroundSession.snapshot())
        } finally {
            AirPlayPersistence.saveWirelessEnabled(context, previousWireless)
            AirPlayPersistence.saveCarBluetoothAudio(context, before)
            appPrefs.edit().putBoolean("notification_asked", previousNotificationAsked).commit()
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [28])
    fun mtkDecoderTuningAppearsOnlyForMtkAndMarksReconnect() {
        AirPlayPersistence.saveMtkDecoderTuning(context, false)
        val screen = openSettings()
        ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
        screen.selectedMtkDecoderName = { null }
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
        assertFalse(texts(screen).any { it.text == screen.getString(R.string.settings_mtk_decoder_tuning) })

        val decoderName = "OMX.MTK.VIDEO.DECODER.HEVC"
        screen.selectedMtkDecoderName = { decoderName }
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
        assertTrue(texts(screen).any {
            it.text == screen.getString(R.string.settings_mtk_decoder_tuning_description, decoderName)
        })

        val session = mock(CarPlayController::class.java)
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) {}
        CarPlayBackgroundSession.active = true
        try {
            val setting = descendants(screen.window.decorView).filterIsInstance<Switch>()
                .single { it.contentDescription == screen.getString(R.string.settings_mtk_decoder_tuning) }
            assertFalse(setting.isChecked)
            setting.performClick()

            assertTrue(AirPlayPersistence.loadMtkDecoderTuning(context))
            assertTrue(PendingReconnect.isPending(session))
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
        } finally {
            AirPlayPersistence.saveMtkDecoderTuning(context, false)
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [28, 33])
    fun disablingMediaKeyAudioFocusIsOptInAndMarksTheActiveSessionForReconnect() {
        AirPlayPersistence.saveDisableMediaKeyAudioFocus(context, false)
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { stops++ }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            PendingReconnect.clear()
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            val setting = descendants(screen.window.decorView).filterIsInstance<Switch>()
                .single { it.contentDescription == screen.getString(R.string.settings_disable_media_key_audio_focus) }
            assertFalse(setting.isChecked)

            setting.performClick()

            assertTrue(AirPlayPersistence.loadDisableMediaKeyAudioFocus(context))
            assertTrue(PendingReconnect.isPending(session))
            assertEquals(View.VISIBLE, ReflectionHelpers.getField<View>(screen, "reconnectBar").visibility)
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
            assertEquals(0, stops)
            assertEquals(null, shadowOf(screen).nextStartedActivity)
        } finally {
            AirPlayPersistence.saveDisableMediaKeyAudioFocus(context, false)
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [28, 33])
    fun theAudioFocusAutoYieldSwitchMarksTheActiveSessionForReconnect() {
        // The sink reads this flag once, when it is built, so the change lands on the next session.
        AirPlayPersistence.saveAudioFocusEnabled(context, true)
        assertTrue(AirPlayPersistence.loadAudioFocusAutoYield(context))
        val screen = openSettings()
        val session = mock(CarPlayController::class.java)
        var stops = 0
        CarPlayBackgroundSession.store(session, mock(AndroidMediaSink::class.java), 800, 480, Any(),
            CarPlaySessionDisplay(800, 480, Surface.ROTATION_0, false, false, 800, 480)) { stops++ }
        CarPlayBackgroundSession.active = true
        try {
            ReflectionHelpers.setField(screen, "settingsCategory", SettingsCategory.ADVANCED)
            PendingReconnect.clear()
            ReflectionHelpers.callInstanceMethod<Unit>(screen, "render")
            val setting = descendants(screen.window.decorView).filterIsInstance<Switch>()
                .single { it.contentDescription == screen.getString(R.string.audio_focus_auto_yield) }
            assertTrue(setting.isChecked)
            setting.performClick()

            assertFalse(AirPlayPersistence.loadAudioFocusAutoYield(context))
            assertTrue(PendingReconnect.isPending(session))
            assertEquals(View.VISIBLE, ReflectionHelpers.getField<View>(screen, "reconnectBar").visibility)
            assertSame(session, CarPlayBackgroundSession.snapshot()?.controller)
            assertEquals(0, stops)
            assertEquals(null, shadowOf(screen).nextStartedActivity)
        } finally {
            CarPlayBackgroundSession.clear()
            PendingReconnect.clear()
        }
    }

    @Test
    @Config(sdk = [29], qualifiers = "en-w1000dp-h700dp")
    fun expandedRailStaysOutsideTheScrollingCategory() {
        val screen = openSettings()
        val categoryScroll = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")
        val railDestination = descendants(screen.window.decorView).first {
            it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) &&
                descendants(it).filterIsInstance<ImageView>().count() == 1
        }

        assertTrue(texts(screen).any { it.text == screen.getString(R.string.reset_carplay_wi_fi) && isInside(it, categoryScroll) })
        assertFalse(isInside(railDestination, categoryScroll))
    }

    @Test
    @Config(sdk = [29], qualifiers = "en-w1000dp-h700dp")
    fun expandedRailUsesAnIconForEveryDestination() {
        val screen = openSettings()
        val rail = ReflectionHelpers.getField<ScrollView>(screen, "settingsRailScroll")
        val destinations = descendants(rail).filter { destination ->
            destination.contentDescription?.startsWith("Open ") == true &&
                destination.contentDescription?.endsWith(" settings") == true &&
                descendants(destination).filterIsInstance<ImageView>().count() == 1
        }.toList()
        assertEquals(SettingsCategory.entries.size, destinations.size)
        destinations.forEach { destination ->
            assertEquals(1, descendants(destination).filterIsInstance<ImageView>().count())
        }
    }

    @Test fun compactOverviewCategoriesHaveIcons() {
        val screen = openSettings()
        listOf(SettingsCategory.ADVANCED, SettingsCategory.ADVANCED, SettingsCategory.ADVANCED,
            SettingsCategory.ADVANCED, SettingsCategory.ADVANCED).forEach { category ->
            val title = ReflectionHelpers.callInstanceMethod<String>(screen, "settingsCategoryTitle",
                ReflectionHelpers.ClassParameter(SettingsCategory::class.java, category))
            val destination = descendants(screen.window.decorView).single {
                it.contentDescription == screen.getString(R.string.settings_open_category, title)
            }
            assertEquals(1, descendants(destination).filterIsInstance<ImageView>().count())
        }
    }

    @Test fun overviewLinksToEveryOtherCategory() {
        val screen = openSettings()
        (SettingsCategory.entries - SettingsCategory.OVERVIEW).forEach { category ->
            val title = ReflectionHelpers.callInstanceMethod<String>(screen, "settingsCategoryTitle",
                ReflectionHelpers.ClassParameter(SettingsCategory::class.java, category))
            assertTrue(category.name, descendants(screen.window.decorView).any {
                it.contentDescription == screen.getString(R.string.settings_open_category, title)
            })
        }
    }

    @Test fun headerActionsShareOneHeight() = assertHeaderActionsShareOneHeight()

    @Test
    @Config(sdk = [29], qualifiers = "en-w400dp-h700dp-port")
    fun compactHeaderActionsShareOneHeight() = assertHeaderActionsShareOneHeight()

    private fun assertHeaderActionsShareOneHeight() {
        val screen = openSettings()
        val appearance = descendants(screen.window.decorView).single { it.tag == "app_appearance_button" }
        val actions = (appearance.parent as ViewGroup).let { header ->
            (0 until header.childCount).map(header::getChildAt)
                .filter { it is android.widget.Button || it is android.widget.ImageButton || it is EditText }
        }
        assertTrue(actions.size >= 3)
        assertEquals(1, actions.map { it.layoutParams.height }.toSet().size)
    }

    @Test fun compactLanguageAndAboutDestinationsWork() {
        verifyLanguageAndAboutDestinations(expanded = false)
    }

    @Test
    @Config(qualifiers = "en-w1000dp-h700dp")
    fun expandedLanguageAndAboutDestinationsWork() {
        verifyLanguageAndAboutDestinations(expanded = true)
    }

    private fun verifyLanguageAndAboutDestinations(expanded: Boolean) {
        val screen = openSettings()
        val categoryScroll = ReflectionHelpers.getField<ScrollView>(screen, "rootScroll")
        // Overview ends with Advanced, then About.
        run {
            val titles = descendants(categoryScroll).mapNotNull { it.contentDescription?.toString() }.toList()
            val advanced = screen.getString(R.string.settings_open_category, screen.getString(R.string.settings_advanced))
            val about = screen.getString(R.string.settings_open_category, screen.getString(R.string.about))
            assertTrue(titles.indexOf(advanced) >= 0)
            assertEquals(titles.indexOf(advanced) + 1, titles.indexOf(about))
        }
        fun open(title: Int) {
            descendants(screen.window.decorView).first {
                it.contentDescription == screen.getString(R.string.settings_open_category, screen.getString(title))
            }.performClick()
        }
        // Language is a card under Advanced.
        assertFalse(texts(screen).any { it.text == screen.getString(R.string.language_hint) })
        open(R.string.settings_advanced)
        assertEquals(SettingsCategory.ADVANCED, ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.language_hint) })
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "openSettingsCategory",
            ReflectionHelpers.ClassParameter(SettingsCategory::class.java, SettingsCategory.OVERVIEW))
        open(R.string.about)
        assertEquals(SettingsCategory.ABOUT, ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        assertTrue(texts(screen).any { it.text == screen.getString(R.string.carplay_at_home_in_your_car) })
        screen.onBackPressedDispatcher.onBackPressed()
        if (expanded) {
            assertEquals("home", ReflectionHelpers.getField<String>(screen, "page"))
        } else {
            assertEquals("settings", ReflectionHelpers.getField<String>(screen, "page"))
            assertEquals(SettingsCategory.OVERVIEW, ReflectionHelpers.getField<SettingsCategory>(screen, "settingsCategory"))
        }
    }

    private fun installBydSettingsPackage() {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.byd.carsettings"
            applicationInfo = ApplicationInfo().apply {
                packageName = "com.byd.carsettings"
                flags = ApplicationInfo.FLAG_SYSTEM
            }
        })
    }

    @Implements(CarHotspotSetup::class, isInAndroidSdk = false)
    internal class HotspotSearchProbe {
        /** The car's approval dialog, answered once [answer] opens. [check] may still be refused after it, as on a car. */
        @Implementation
        fun grant(context: Context, permissions: List<CarHotspotSetup.Permission>, adb: LocalAdb): LocalAdb.Access {
            requested = permissions
            answer.await(10, TimeUnit.SECONDS)
            return granted
        }

        @Implementation fun check(context: Context, adb: LocalAdb): LocalAdb.Access {
            workers += Thread.currentThread()
            entered.countDown()
            return result
        }

        companion object {
            @Volatile var granted = LocalAdb.Access.READY

            fun joinPermissionsChecks() = join("diplay-permissions-adb")

            /** Ends an open approval and waits for the page's threads, so none of them reaches into the next test. */
            fun finish() {
                answer.countDown()
                join("diplay-permissions-")
                granted = LocalAdb.Access.READY
            }

            private fun join(prefix: String) = Thread.getAllStackTraces().keys
                .filter { it.name.startsWith(prefix) }.forEach { it.join(10_000) }

            @Volatile var answer = CountDownLatch(0)
            @Volatile var requested: List<CarHotspotSetup.Permission>? = null
            val workers = CopyOnWriteArrayList<Thread>()
            var entered = CountDownLatch(1)
            @Volatile var result = LocalAdb.Access.READY
        }
    }

    private fun openSettings(): DiPlayActivity = Robolectric.buildActivity(
        DiPlayActivity::class.java,
        Intent(context, DiPlayActivity::class.java).putExtra("page", "settings"),
    ).setup().get().also { activity = it }

    private fun openConnection(screen: DiPlayActivity) = descendants(screen.window.decorView)
        .single { it.contentDescription == screen.getString(R.string.settings_open_category, screen.getString(R.string.settings_advanced)) }
        .performClick()

    private fun awaitHotspotProbe() {
        assertTrue(HotspotSearchProbe.entered.await(3, TimeUnit.SECONDS))
        HotspotSearchProbe.workers.forEach { it.join(3_000) }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun openConnectionSetupFromSettings(): DiPlayActivity = openSettings().also { screen ->
        descendants(screen.window.decorView)
            .single { it.contentDescription == screen.getString(R.string.settings_open_category,
                screen.getString(R.string.settings_advanced)) }
            .performClick()
        texts(screen).single { it.text == screen.getString(R.string.open_connection_setup) }.performClick()
        assertEquals("connection", ReflectionHelpers.getField<String>(screen, "page"))
    }

    private fun layoutRoot(screen: DiPlayActivity) {
        val root = screen.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val metrics = screen.resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun isInside(view: View, ancestor: View): Boolean =
        generateSequence(view.parent) { it.parent }.any { it === ancestor }

    private fun texts(screen: DiPlayActivity) = descendants(screen.window.decorView).filterIsInstance<TextView>()

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }
}
