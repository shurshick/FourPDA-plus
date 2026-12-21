package io.github.shurshick.fourpdaplus.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element


data class ProfileLink(val label: String, val url: String)

data class ProfileField(val label: String, val value: String, val links: List<ProfileLink>)

data class ProfileAward(val name: String, val description: String, val date: String, val image: String?, val count: String, val link: ProfileLink?)

data class ForumProfile(
    val name: String,
    val avatar: String?,
    val rank: String,
    val title: String,
    val activity: List<ProfileField>,
    val forumStats: List<ProfileField>,
    val siteStats: List<ProfileField>,
    val about: ProfileField?,
    val personal: List<ProfileField>,
    val contacts: List<ProfileLink>,
    val devices: List<ProfileField>,
    val awards: List<ProfileAward>,
    val warnings: List<ProfileField>,
    val notebook: String,
    val canEdit: Boolean,
)

internal fun parseProfile(doc: Document): Page.Profile? {
    val box = doc.selectFirst(".user-box") ?: return null
    val name = box.selectFirst("h1, .profile-name")?.text()?.takeIf(String::isNotBlank) ?: return null
    val card = box.closest("ul") ?: box
    val stats = card.select(".statistic-box > div")
    val forum = stats.firstOrNull { it.selectFirst("h3")?.text()?.startsWith("Форум", true) == true }
        ?: stats.getOrNull(1)
    val site = stats.firstOrNull { it.selectFirst("h3")?.text()?.startsWith("Сайт", true) == true }
    val sections = card.children().filter { it.tagName() == "li" }
    val personal = sections.firstOrNull { it.selectFirst(".heading h2")?.text() == "Личные данные" }
    val profile = ForumProfile(
        name = name,
        avatar = box.selectFirst(".photo img[src]")?.mediaUrl(),
        rank = box.selectFirst("h2")?.text().orEmpty(),
        title = box.selectFirst(".title")?.text().orEmpty(),
        activity = box.parent()?.selectFirst(".info-list")?.fields().orEmpty(),
        forumStats = forum?.selectFirst(".info-list")?.fields().orEmpty(),
        siteStats = site?.selectFirst(".info-list")?.fields().orEmpty(),
        about = card.selectFirst(".u-note")?.let { ProfileField("", it.wholeText().trim(), it.links()) }
            ?.takeIf { it.value.isNotBlank() || it.links.isNotEmpty() },
        personal = personal?.children()?.firstOrNull { it.hasClass("info-list") }?.fields().orEmpty(),
        contacts = card.selectFirst(".contact-social")?.links().orEmpty(),
        devices = personal?.children()?.filter { it.hasClass("info-list") }?.drop(1)?.flatMap(Element::fields).orEmpty(),
        awards = card.select(".showuser-reward").mapNotNull { row ->
            val title = row.selectFirst(".reward-title")?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            ProfileAward(title, row.selectFirst(".reward-desc")?.text().orEmpty(),
                row.selectFirst(".reward-date")?.text().orEmpty(), row.selectFirst("img[src]")?.mediaUrl(),
                row.selectFirst(".reward-count")?.text().orEmpty(), row.profileLink(title))
        },
        warnings = card.selectFirst(".alert-log-list")?.fields().orEmpty(),
        notebook = card.selectFirst("textarea.profile-textarea")?.wholeText()?.trim().orEmpty(),
        canEdit = card.selectFirst(".profile-edit-links a[href]") != null,
    )
    return Page.Profile(profile)
}

private fun Element.fields(): List<ProfileField> = children().mapNotNull { row ->
    val title = row.selectFirst(".title")?.text().orEmpty().trimEnd(':')
    val area = row.selectFirst(".area")
    val links = (area ?: row).links()
    val value = area?.text().orEmpty().ifBlank {
        row.clone().apply { select(".title").remove() }.text()
    }
    if (value.isBlank() && links.isEmpty()) null else ProfileField(title, value, links)
}

private fun Element.links(): List<ProfileLink> = select("a[href]").mapNotNull { it.profileLink(it.text()) }.distinctBy(ProfileLink::url)

private fun Element.profileLink(label: String): ProfileLink? {
    val url = absUrl("href").toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() } ?: return null
    if (label.isBlank()) return null
    return ProfileLink(label, url.toString())
}

private fun Element.mediaUrl(): String? = absUrl("src").toHttpUrlOrNull()
    ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
    ?.toString()
