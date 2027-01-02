// YunX-Unified (云析) · AGPL-3.0-or-later · AI-5 回归用例
// 5 语言 × 9 功能资源文件合并校验 / 目录回退 / 主题与语言控制器
package com.yunx.core.i18n

import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.ValidatingSettingsStore
import com.yunx.core.storage.InMemoryKeyValueStorage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun resourcesRoot(): File {
    var dir = File(System.getProperty("user.dir")).canonicalFile
    repeat(5) {
        val candidate = File(dir, "resources/values/strings_settings.xml")
        if (candidate.isFile) return dir
        dir = dir.parentFile ?: return dir
    }
    error("找不到 resources/values/strings_settings.xml（从 ${System.getProperty("user.dir")} 向上查找）")
}

private fun loadAll(root: File = resourcesRoot()): Map<AppLanguage, Map<String, Map<String, String>>> =
    AppLanguage.values().associateWith { lang ->
        StringResourceFiles.SETTINGS_FILES.associateWith { name ->
            val file = File(root, "resources/${lang.resourceDir}/$name")
            if (file.isFile) XmlStringResources.parse(file.readText()) else emptyMap()
        }
    }

class I18nResourceTest {
    @Test
    fun `five languages and nine feature files all exist`() {
        val root = resourcesRoot()
        AppLanguage.values().forEach { lang ->
            StringResourceFiles.SETTINGS_FILES.forEach { name ->
                val file = File(root, "resources/${lang.resourceDir}/$name")
                assertTrue(file.isFile, "缺少 ${lang.tag}/$name")
            }
        }
        assertEquals(50, AppLanguage.values().size * StringResourceFiles.SETTINGS_FILES.size)
    }

    @Test
    fun `merged resources are complete and consistent`() {
        val byLanguage = loadAll()
        val validation = StringResourceMerger.validate(byLanguage)
        assertTrue(validation.ok, validation.summary())
        val merged = StringResourceMerger.merge(byLanguage)
        assertEquals(384, merged[AppLanguage.ZH_HANS]!!.size)
        AppLanguage.values().forEach { assertEquals(384, merged[it]!!.size) }
        assertEquals("设置", merged[AppLanguage.ZH_HANS]!!["settings_title"])
        assertEquals("Settings", merged[AppLanguage.EN]!!["settings_title"])
        assertFalse(merged[AppLanguage.ZH_HANT]!!["settings_title"] == "设置")
    }

    @Test
    fun `validator reports missing keys duplicates and placeholder mismatch`() {
        val byLanguage = loadAll().toMutableMap()
        val broken = byLanguage[AppLanguage.FR]!!.toMutableMap()
        val settings = broken["strings_settings.xml"]!!.toMutableMap()
        settings.remove("settings_title")
        settings["settings_language_desc"] = "langue sans placeholder"
        broken["strings_settings.xml"] = settings
        byLanguage[AppLanguage.FR] = broken
        val validation = StringResourceMerger.validate(byLanguage)
        assertFalse(validation.ok)
        assertTrue(validation.missing[AppLanguage.FR]!!.contains("settings_title"))
        assertTrue(validation.placeholderMismatch.any { it.contains("fr/settings_language_desc") })
        assertEquals(setOf("1:s"), StringResourceMerger.placeholders("界面语言：%1\$s"))
    }

    @Test
    fun `xml parser unescapes and supports arrays`() {
        val parsed = XmlStringResources.parse("""<resources><!-- c --><string name="a">A&amp;B\nC</string><string name="arr"><item>one</item><item>two</item></string></resources>""")
        assertEquals("A&B\nC", parsed["a"])
        assertEquals("one\ntwo", parsed["arr"])
    }

    @Test
    fun `catalog falls back to simplified chinese and formats placeholders`() {
        val byLanguage = loadAll()
        val resolver = object : StringResourceResolver {
            override fun load(language: AppLanguage): Map<String, String> = StringResourceMerger.merge(byLanguage)[language]!!
        }
        val fr = StringCatalog.create(AppLanguage.FR, resolver)
        assertEquals("Langue d'affichage : 简体中文", fr.get("settings_language_desc", "简体中文"))
        val fallbackOnly = StringCatalog(AppLanguage.EN, mapOf("other" to "Other"), mapOf("settings_title" to "设置"))
        assertEquals("设置", fallbackOnly["settings_title"])
        assertTrue(fr.has("settings_title"))
        assertEquals("missing_key", fr["missing_key"])
        assertEquals(AppLanguage.JA, AppLanguage.fromTag("ja"))
        assertEquals(AppLanguage.ZH_HANS, AppLanguage.fromTag("unknown"))
    }

    @Test
    fun `jvm resource resolver loads all settings keys`() {
        val resolver = JvmStringResourceResolver(root = "${resourcesRoot()}/resources")
        assertEquals(384, resolver.load(AppLanguage.ZH_HANS).size)
        assertEquals("Settings", resolver.load(AppLanguage.EN)["settings_title"])
        assertTrue(resolver.validate().ok, resolver.validate().summary())
    }

    @Test
    fun `theme controller reads writes and resets`() {
        val store = ValidatingSettingsStore(InMemoryKeyValueStorage())
        val theme = ThemeController(store)
        val initial = theme.state()
        assertEquals(AppLanguage.ZH_HANS, initial.language)
        assertEquals(0xFF415F91L, initial.effectiveSeedColor)
        theme.setLanguage(AppLanguage.FR)
        theme.setSeedColor(0xFF123456L)
        assertEquals("fr", store.get(SettingsKeys.LANGUAGE))
        assertEquals("2", store.get(SettingsKeys.THEME_COLOR_MODE))
        assertEquals(0xFF123456L, theme.state().effectiveSeedColor)
        theme.setDynamicColor(true)
        assertEquals(0xFF123456L, theme.state(0xFFABCDEF).effectiveSeedColor) // 自定义色优先
        theme.resetTheme()
        assertEquals(0xFF415F91L, theme.state().effectiveSeedColor)
        assertEquals("0", store.get(SettingsKeys.THEME_COLOR_MODE))
    }
}
