// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 创建分享：有效期档位 + 提取码规则（可选/必填/自动/服务端生成），不支持平台显示原因。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/data/cloud/drive_provider.dart (SharePasscodeMode / ShareExpireOption)
// references/YunX/.../data/network/model/ShareExpire.kt
package com.yunx.core.cloud

/** 创建分享的表单请求。 */
data class ShareCreateRequest(
    val files: List<CloudFileEntry>,
    val title: String = "",
    val withPassword: Boolean = false,
    val passcode: String = "",
    val expireType: Int = 1,
)

/** 校验结果：可提交时 normalized 带实际下发的参数（服务端生成模式会把 passcode 清空）。 */
data class ShareCreatePlan(
    val valid: Boolean,
    val reason: String? = null,
    val expireType: Int = 1,
    val passcode: String? = null,
    val withPassword: Boolean = false,
    val showPasscodeInput: Boolean = false,
    val hint: String = "",
)

/** 创建分享与转存的统一策略；两端 UI 只消费 ShareCreatePlan，不各自写规则。 */
object SharePolicy {
    private const val PASSCODE_LENGTH = 4

    fun plan(platform: CloudPlatform, request: ShareCreateRequest): ShareCreatePlan {
        val set = CloudCapabilities.of(platform)
        if (!set.shareCreate) return ShareCreatePlan(false, "该平台暂不支持创建分享")
        if (request.files.isEmpty()) return ShareCreatePlan(false, "请先选择要分享的文件")
        val allowed = set.expireOptions.map { it.value }
        if (request.expireType !in allowed) {
            return ShareCreatePlan(false, "有效期档位不在该平台支持范围内：${allowed.joinToString(",")}")
        }
        return when (set.passcodeMode) {
            PasscodeMode.OPTIONAL -> {
                if (!request.withPassword) ShareCreatePlan(true, expireType = request.expireType, showPasscodeInput = true)
                else passcodeOrError(request, set, showInput = true, required = false)
            }
            PasscodeMode.REQUIRED -> passcodeOrError(request, set, showInput = true, required = true)
            PasscodeMode.REQUIRED_OR_AUTO -> {
                // 迅雷：必须带提取码，但留空由服务端自动生成。
                if (request.passcode.isBlank()) ShareCreatePlan(
                    true, expireType = request.expireType, passcode = null, withPassword = true,
                    showPasscodeInput = true, hint = "留空由服务端自动生成提取码",
                ) else passcodeOrError(request, set, showInput = true, required = true)
            }
            PasscodeMode.SERVER_GENERATED -> ShareCreatePlan(
                true, expireType = request.expireType, passcode = null, withPassword = true,
                showPasscodeInput = false, hint = "提取码由服务端生成，界面不提供输入",
            )
        }
    }

    private fun passcodeOrError(
        request: ShareCreateRequest, set: CloudCapabilitySet, showInput: Boolean, required: Boolean,
    ): ShareCreatePlan {
        val code = request.passcode.trim()
        if (code.length != PASSCODE_LENGTH || !code.all { it.isLetterOrDigit() }) {
            return ShareCreatePlan(false, "提取码需为 $PASSCODE_LENGTH 位字母或数字", showPasscodeInput = showInput)
        }
        return ShareCreatePlan(
            true, expireType = request.expireType, passcode = code,
            withPassword = true, showPasscodeInput = showInput,
            hint = if (required) "该平台创建分享必须设置提取码" else "",
        )
    }

    /** 转存守卫：不支持时返回可读原因（蓝奏云提示「先下载再上传」）。 */
    fun saveGuard(platform: CloudPlatform): CapabilityCell = CloudCapabilities.of(platform).action(CloudAction.SHARE_SAVE)

    /** UI 展示的有效期档位；平台无档位时返回空列表隐藏选择器。 */
    fun expireOptions(platform: CloudPlatform): List<ExpireOption> = CloudCapabilities.of(platform).expireOptions

    /** 提取码输入是否需要展示；SERVER_GENERATED 一律不展示。 */
    fun showPasscodeInput(platform: CloudPlatform): Boolean =
        CloudCapabilities.of(platform).passcodeMode != PasscodeMode.SERVER_GENERATED
}
