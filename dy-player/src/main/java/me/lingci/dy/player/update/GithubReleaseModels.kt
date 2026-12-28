package me.lingci.dy.player.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GithubReleaseDto(
    @SerialName("tag_name")
    val tagName: String = "",
    @SerialName("name")
    val name: String = "",
    @SerialName("body")
    val body: String = "",
    @SerialName("draft")
    val draft: Boolean = false,
    @SerialName("prerelease")
    val prerelease: Boolean = false,
    @SerialName("html_url")
    val htmlUrl: String = "",
    @SerialName("published_at")
    val publishedAt: String = "",
    @SerialName("assets")
    val assets: List<GithubReleaseAssetDto> = emptyList()
)

@Serializable
data class GithubReleaseAssetDto(
    @SerialName("name")
    val name: String = "",
    @SerialName("size")
    val size: Long = 0L,
    @SerialName("content_type")
    val contentType: String = "",
    @SerialName("browser_download_url")
    val browserDownloadUrl: String = ""
)

data class ReleaseUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkAsset: GithubReleaseAssetDto?,
    val expectedSha256: String?
)
