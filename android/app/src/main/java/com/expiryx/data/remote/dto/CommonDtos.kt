package com.expiryx.data.remote.dto

import com.google.gson.annotations.SerializedName

data class MessageResponse(val message: String)

data class PaginatedResponse<T>(
    val items: List<T>,
    val total: Int,
    val page: Int,
    @SerializedName("page_size") val pageSize: Int,
    @SerializedName("total_pages") val totalPages: Int
)

data class CategoryDto(
    val id: String,
    val name: String,
    val slug: String,
    val description: String? = null,
    @SerializedName("is_active") val isActive: Boolean = true,
    @SerializedName("display_order") val displayOrder: Int = 0
)

data class CategoryCreateRequest(
    val name: String,
    val description: String? = null,
    @SerializedName("display_order") val displayOrder: Int = 0
)
