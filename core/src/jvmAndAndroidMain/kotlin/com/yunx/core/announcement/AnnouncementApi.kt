// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 公告 API 客户端（v1.0.0）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/announcement/AnnouncementApi.kt
// references/YunX-Desktop/.../data/announcement/AnnouncementApi.kt
// references/yunx_flutter/lib/data/announcement/announcement_api.dart
// 工具链: org.json（Android 内置 / JVM org.json:json:20240303），调用方在 IO 线程执行。
package com.yunx.core.announcement

import com.yunx.core.storage.HttpTransport
import org.json.JSONArray
import org.json.JSONObject

/** 只用两个公开接口；管理端 /api/v1/admin/ * 一律不碰。 */
class AnnouncementApi(
    private val http: HttpTransport,
    private val baseUrl: String = BASE_URL,
) : AnnouncementApiClient {
    companion object {
        const val BASE_URL = "http://yunx.cyqawa.os.kg"
        const val PAGE_SIZE = 100
    }

    override fun fetchPage(page: Int, pageSize: Int): AnnouncementResult<AnnouncementPage> {
        val url = "$baseUrl/api/v1/announcements?page=$page&pageSize=$pageSize"
        return request(url) { json ->
            val data = json.optJSONObject("data") ?: json
            val list = mutableListOf<Announcement>()
            data.optJSONArray("list")?.let { arr: JSONArray ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { obj -> parseAnnouncement(obj)?.let(list::add) }
                }
            }
            AnnouncementPage(
                total = data.optInt("total"),
                page = data.optInt("page", page),
                pageSize = data.optInt("pageSize", pageSize),
                totalPages = data.optInt("totalPages"),
                hasMore = data.optBoolean("hasMore", page * pageSize < data.optInt("total")),
                list = list,
            )
        }
    }

    override fun fetchDetail(id: String): AnnouncementResult<Announcement> {
        val url = "$baseUrl/api/v1/announcements/${id.encodeUrlSegment()}"
        return request(url) { json ->
            val data = json.optJSONObject("data") ?: json
            parseAnnouncement(data) ?: throw IllegalArgumentException("公告详情字段不完整")
        }
    }

    /** 成功与否看响应体 success 字段（业务失败与 HTTP 错误码分离）。 */
    private fun <T> request(url: String, parse: (JSONObject) -> T): AnnouncementResult<T> {
        return try {
        val response = http.get(url)
        if (response.code !in 200..299) return AnnouncementResult.Failure("HTTP ${response.code}")
        val json = JSONObject(response.body)
        if (!json.optBoolean("success", false)) {
            return AnnouncementResult.Failure(json.optString("message", "服务端返回失败"))
        }
        AnnouncementResult.Success(parse(json))
        } catch (t: Throwable) {
            AnnouncementResult.Failure(t.message ?: "公告请求失败")
        }
    }

    private fun parseAnnouncement(obj: JSONObject): Announcement? {
        val id = obj.optString("id", "")
        if (id.isEmpty()) return null
        val publisherObj = obj.optJSONObject("publisher")
        val images = mutableListOf<String>()
        obj.optJSONArray("images")?.let { arr: JSONArray ->
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "")
                if (v.isNotEmpty() && v !in images) images.add(v)
            }
        }
        return Announcement(
            id = id,
            title = obj.optString("title"),
            summary = obj.optString("summary"),
            content = obj.optString("content", "").takeIf { it.isNotEmpty() },
            coverImage = obj.optString("coverImage", "").takeIf { it.isNotEmpty() },
            images = images,
            publishAt = obj.optString("publishAt", "").takeIf { it.isNotEmpty() },
            author = obj.optString("author"),
            viewCount = obj.optLong("viewCount"),
            publisher = Publisher(publisherObj?.optString("name").orEmpty(), publisherObj?.optString("avatarUrl", "")?.takeIf { it.isNotEmpty() }),
            isPinned = obj.optBoolean("isPinned", false),
            pinnedAt = obj.optString("pinnedAt", "").takeIf { it.isNotEmpty() },
            pinExpireAt = obj.optString("pinExpireAt", "").takeIf { it.isNotEmpty() },
            sortOrder = obj.optInt("sortOrder"),
            createdAt = obj.optString("createdAt", "").takeIf { it.isNotEmpty() },
            updatedAt = obj.optString("updatedAt", "").takeIf { it.isNotEmpty() },
        )
    }

    private fun String.encodeUrlSegment(): String =
        java.net.URLEncoder.encode(this, "UTF-8")
}
