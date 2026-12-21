package io.github.shurshick.fourpdaplus.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ForumProfileTest {
    private val page = Site.profile("123")

    @Test fun extractsProfileFromServerMarkupWithOpaqueOuterClass() {
        val html = """
            <ul class="opaque">
              <li><div class="user-box"><div class="photo"><img src="/forum/uploads/av-123.png"></div>
                <h1>Участник</h1><span class="title">Автор</span><h2>Постоянный</h2></div>
                <ul class="info-list"><li><span class="title">Регистрация:</span><div class="area">2009</div></li></ul>
                <div class="u-note">Первая строка<br>Вторая строка <a href="https://example.test/">Сайт</a></div>
              </li>
              <li><div class="heading"><h2>Личные данные</h2></div>
                <ul class="info-list"><li><span class="title">Город:</span><div class="area">Москва</div></li></ul>
                <h3>Контакты</h3><div class="contact-social"><a href="/forum/index.php?act=qms&amp;mid=123">QMS</a>
                  <a href="javascript:alert(1)">Ложная ссылка</a></div>
                <h3>Устройства</h3><ul class="info-list"><li><a href="/forum/index.php?showtopic=42">Устройство</a></li></ul>
              </li>
              <li><div class="statistic-box">
                <div><h3>Сайт:</h3><ul class="info-list"><li><span class="title">Постов:</span><div class="area">2</div></li></ul></div>
                <div><h3>Форум:</h3><ul class="info-list"><li><span class="title">Репутация:</span><div class="area">48</div></li>
                  <li><span class="title">Постов:</span><div class="area">1825</div></li></ul></div>
              </div></li>
              <li><a href="/forum/index.php?showuser=123" class="showuser-reward">
                <h3 class="reward-title">Релизер</h3><div class="reward-count">1</div>
              </a></li>
              <li><textarea class="profile-textarea">Запись в блокноте</textarea></li>
            </ul>
        """.trimIndent()
        val content = FourPdaParser().parse(page, HtmlPage(page.url, html, 0)) as Page.Profile
        val profile = content.value
        assertEquals("Участник", profile.name)
        assertEquals("Постоянный", profile.rank)
        assertEquals("https://4pda.to/forum/uploads/av-123.png", profile.avatar)
        assertEquals("2009", profile.activity.single().value)
        assertEquals("48", profile.forumStats.first().value)
        assertEquals("2", profile.siteStats.single().value)
        assertEquals("https://example.test/", profile.about?.links?.single()?.url)
        assertEquals("Москва", profile.personal.single().value)
        assertEquals("QMS", profile.contacts.single().label)
        assertEquals("Устройство", profile.devices.single().links.single().label)
        assertEquals("Релизер", profile.awards.single().name)
        assertEquals("Запись в блокноте", profile.notebook)
        assertFalse(profile.canEdit)
    }

    @Test fun acceptsCompactGuestProfileAndRejectsNonProfileHtml() {
        val parser = FourPdaParser()
        val view = parser.parse(page, HtmlPage(page.url, """<div class="user-box"><h1>Участник</h1></div>""", 0)) as Page.Profile
        assertNull(view.value.avatar)
        assertEquals(emptyList<ProfileField>(), view.value.forumStats)
        assertNull(parser.parse(page, HtmlPage(page.url, "<h1>Вход</h1>", 0)))
    }
}
