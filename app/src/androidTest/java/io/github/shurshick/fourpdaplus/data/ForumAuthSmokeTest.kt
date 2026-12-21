package io.github.shurshick.fourpdaplus.data

import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ForumAuthSmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sessionRoundTripsWithKeystoreAndClears() {
        val id = "fourpda-auth-test-${UUID.randomUUID()}"
        val store = AccountStore(context, id)
        val cookie = requireNotNull(Cookie.parse(forumHome, "member_id=123; Path=/forum/; Max-Age=3600; Secure; HttpOnly"))
        val saved = SavedAccount("123", "Member", listOf(cookie))
        try {
            store.save(saved)
            assertEquals("123", AccountStore(context, id).read()?.id)
            assertEquals("123", ForumCookies(store.read()!!.cookies).memberId())
            assertFalse(context.noBackupFilesDir.resolve(id).readBytes().toString(Charsets.ISO_8859_1).contains("member_id"))
        } finally {
            store.clear()
        }
        assertNull(store.read())
    }

    @Test
    fun loadsLiveCaptchaWithoutSubmittingCredentials(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live4pda") == "true")
        val auth = ForumAuth(siteConnection(), AccountStore(context))
        val challenge = auth.challenge()
        assertNotNull(challenge.form.hidden["captcha-sig"])
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(challenge.image, 0, challenge.image.size, bounds)
        assertTrue(bounds.outWidth in 1..1024 && bounds.outHeight in 1..1024)
        assertNull(auth.account.value)
    }

    @Test
    fun checksExactStormArchiveAsGuest(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live4pda") == "true")
        val http = siteConnection()
        val raw = SiteHttp(pageClient(http)).get(attachmentIndex("1116225")) as FetchResult.Ok
        val archive = requireNotNull(parseAttachments(raw.page)).firstOrNull {
            it.name.equals("Storm_F8-ULTRA_V9.0_Ultimate.so.zip", ignoreCase = true)
        } ?: error("The archive seen in the reference screenshot is absent from the public file index")
        var bytes = 0L
        try {
            AttachmentDownloader(http).download(archive) { _, _, write ->
                write(object : OutputStream() {
                    override fun write(byte: Int) { bytes++ }
                    override fun write(buffer: ByteArray, offset: Int, length: Int) { bytes += length }
                })
            }
            android.util.Log.i("FourPdaTest", "Guest ZIP: $bytes bytes received")
        } catch (e: DownloadException) {
            assertEquals(DownloadProblem.Unavailable, e.problem)
            android.util.Log.i("FourPdaTest", "Guest ZIP: HTTP ${e.status}")
        }
    }
}
