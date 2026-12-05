package com.nexora.pockethost

data class SiteProject(
    val id: String,
    val name: String,
    val port: Int,
    val createdAt: Long,
    val slug: String = ProjectAddress.slugify(name)
)