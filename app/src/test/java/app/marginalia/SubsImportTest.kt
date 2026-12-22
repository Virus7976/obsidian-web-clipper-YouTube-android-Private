package app.marginalia

import app.marginalia.data.Channel
import app.marginalia.data.SubsImport
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SubsImportTest {
    private val a = "UCBJycsmduvYEL83R_U4JriQ"
    private val b = "UCsXVk37bltHxD1rDPwtNM8Q"
    private fun url(id: String) = "https://www.youtube.com/channel/$id"

    @Test fun takeoutCsvInAnyLanguageWithCommasInNames() {
        val csv = "\uFEFFID de la chaîne,URL de la chaîne,Titre de la chaîne\n" +
            "$a,http://www.youtube.com/channel/$a,Marques Brownlee\n" +
            "$b,http://www.youtube.com/channel/$b,\"Kurzgesagt, In a Nutshell\"\n"
        assertEquals(listOf(Channel(url(a), "Marques Brownlee"), Channel(url(b), "Kurzgesagt, In a Nutshell")), SubsImport.read(csv))
    }

    @Test fun newPipeJson() {
        val json = """{"app_version":"0.27","app_version_int":999,"subscriptions":[
            {"service_id":0,"url":"https://www.youtube.com/channel/$a","name":"MKBHD"},
            {"service_id":1,"url":"https://soundcloud.com/someone","name":"Not YouTube"},
            {"service_id":0,"url":"https://www.youtube.com/channel/$b","name":"Kurzgesagt"}]}"""
        assertEquals(listOf(Channel(url(a), "MKBHD"), Channel(url(b), "Kurzgesagt")), SubsImport.read(json))
    }

    @Test fun opmlFeeds() {
        val opml = """<?xml version="1.0"?><opml version="1.1"><body><outline text="YouTube Subscriptions">
            <outline text="MKBHD" title="MKBHD" type="rss" xmlUrl="https://www.youtube.com/feeds/videos.xml?channel_id=$a"/>
            <outline text="A blog" type="rss" xmlUrl="https://example.com/feed"/>
            </outline></body></opml>"""
        assertEquals(listOf(Channel(url(a), "MKBHD")), SubsImport.read(opml))
    }

    @Test fun anyTextWithChannelLinksStillWorksOnceEach() {
        val text = "watch https://youtube.com/channel/$a and https://www.youtube.com/channel/$a/videos"
        assertEquals(listOf(Channel(url(a), "")), SubsImport.read(text))
        assertEquals(emptyList<Channel>(), SubsImport.read("nothing here"))
    }

    @Test fun aTakeoutZipIsReadWithoutOpeningIt() {
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("Takeout/YouTube/history/watch-history.json")); z.write("[{\"titleUrl\":\"https://www.youtube.com/channel/$b\"}]".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("Takeout/YouTube/subscriptions/subscriptions.csv")); z.write("Channel Id,Channel Url,Channel Title\n$a,http://www.youtube.com/channel/$a,MKBHD\n".toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        // The subscriptions file wins over other lists that happen to hold channel links.
        assertEquals(listOf(Channel(url(a), "MKBHD")), SubsImport.read(bytes.inputStream()))
    }

    @Test fun channelsAlreadyFollowedAreLeftOut() {
        val have = listOf(Channel("https://www.youtube.com/channel/$a", "MKBHD", "pic"))
        val list = listOf(Channel(url(a), "MKBHD"), Channel(url(b), "Kurzgesagt"))
        assertEquals(listOf(Channel(url(b), "Kurzgesagt")), SubsImport.newOnes(list, have))
    }

    @Test fun csvCells() {
        assertEquals(listOf("a", "b, c", "say \"hi\""), SubsImport.cells("a,\"b, c\",\"say \"\"hi\"\"\""))
    }
}
