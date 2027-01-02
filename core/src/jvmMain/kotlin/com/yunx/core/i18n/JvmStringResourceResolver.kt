// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows/JVM 5 语言资源加载
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/app/src/main/res/values*/strings*.xml（以 Android values-* 为底本）
// docs/YunX五路并行任务分工_均分版.md AI-5 第 4 项（抽取桌面硬编码中文）
package com.yunx.core.i18n

import com.yunx.core.storage.FileAccess
import java.io.File

/** 从工程 resources/<resourceDir>/strings_*.xml 合并；桌面端不再硬编码中文。 */
class JvmStringResourceResolver(
    private val files: FileAccess = com.yunx.core.storage.JvmFileAccess(),
    private val root: String = "resources",
) : StringResourceResolver {
    override fun load(language: AppLanguage): Map<String, String> {
        val dir = "$root/${language.resourceDir}"
        val out = LinkedHashMap<String, String>()
        StringResourceFiles.SETTINGS_FILES.forEach { name ->
            val text = files.readText("$dir/$name") ?: return@forEach
            out.putAll(XmlStringResources.parse(text))
        }
        return out
    }

    /** 桌面版启动时把 5 语言目录合并校验结果写入诊断日志。 */
    fun validate(): ResourceValidation {
        val byLang = AppLanguage.values().associateWith { lang ->
            StringResourceFiles.SETTINGS_FILES.associateWith { name ->
                XmlStringResources.parse(File("$root/${lang.resourceDir}", name).takeIf { it.isFile }?.readText().orEmpty())
            }
        }
        return StringResourceMerger.validate(byLang)
    }
}
