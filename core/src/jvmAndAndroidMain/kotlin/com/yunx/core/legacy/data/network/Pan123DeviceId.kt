/*
 * YunX (云析) - A network drive share-link parser and high-speed downloader for Android.
 * Copyright (C) 2026 CYQawa
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.yunx.core.legacy.data.network


/**
 * 123 云盘的设备标识（`loginuuid` 请求头，32 位十六进制）。
 *
 * 为什么必须持久化：123 把这个值当设备指纹做风控，并且**账号密码登录也带它**。
 * 如果每次启动都换一个（早先的写法是进程内随机），服务端就会一直把我们当成新设备，
 * 登录更容易被要求过验证。生成一次即长期复用，与迅雷设备指纹同一套思路。
 *
 * 未初始化（异常路径）时退化为临时值，只影响风控观感，不影响功能。
 */
object Pan123DeviceId {

    private const val PREFS = "pan123_device"
    private const val KEY_UUID = "login_uuid"
    private const val HEX32 = "^[0-9a-fA-F]{32}$"

    @Volatile
    private var cached: String? = null

    /** Shared core: platform layer may persist this value; fallback keeps protocol stable. */
    fun install() {}

    /** 当前设备标识；未初始化时生成一个临时值（不落盘，等下次启动装配后即稳定） */
    fun value(): String = cached ?: Pan123Constants.newLoginUuid()
}
