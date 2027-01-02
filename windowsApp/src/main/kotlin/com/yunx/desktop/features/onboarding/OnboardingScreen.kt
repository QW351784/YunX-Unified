// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 首次引导
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../ui/screens/OnboardingScreen.kt、references/yunx_flutter/lib/features/onboarding/onboarding_page.dart
package com.yunx.desktop.features.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.settings.YunXServices

@Composable
fun OnboardingScreen(services: YunXServices, onFinish: () -> Unit = {}) {
    val steps = services.onboarding.steps()
    var index by remember { mutableStateOf(0) }
    val step = steps[index.coerceIn(0, steps.lastIndex)]
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(services.strings[step.titleKey], style = MaterialTheme.typography.headlineMedium)
        Text(services.strings[step.bodyKey], Modifier.padding(vertical = 16.dp))
        Button(onClick = {
            if (index < steps.lastIndex) index++ else { services.onboarding.markShown(); onFinish() }
        }) { Text(services.strings[if (index < steps.lastIndex) "onboarding_next" else "onboarding_start"]) }
        Button(onFinish) { Text(services.strings["onboarding_skip"]) }
    }
}
