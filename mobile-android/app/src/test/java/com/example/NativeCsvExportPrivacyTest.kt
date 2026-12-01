package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Student
import com.example.util.CsvExportHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.xmlpull.v1.XmlPullParser
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativeCsvExportPrivacyTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val authority = "${BuildConfig.APPLICATION_ID}.fileprovider"

    @Before
    fun manifestRegistersTheApplicationFileProvider() {
        val provider = requireNotNull(app.packageManager.resolveContentProvider(authority, PackageManager.GET_META_DATA)) {
            "Provider $authority is absent from the packaged application manifest"
        }
        assertEquals(R.xml.file_paths, provider.metaData.getInt("android.support.FILE_PROVIDER_PATHS"))
        assertEquals(false, provider.exported)
        assertTrue(provider.grantUriPermissions)
    }

    @Test
    fun rosterKeepsContactColumnsAndOmitsHealthData() {
        val student = Student(
            student_number = "0021",
            first_name = "Öykü",
            last_name = "İnce",
            class_name = "A;1",
            academic_year = "2026-2027",
            parent_name = "Veli Örnek",
            parent_phone = "05550000000",
            parent_email = "parent@test.invalid",
            birth_date = "2017-01-02",
            allergies_or_diet = "Sentetik alerji",
            health_notes = "Sentetik sağlık notu",
            blood_type = "AB+"
        )
        val originalContents = buildString { CsvExportHelper.writeStudentRoster(this, listOf(student)) }
        val lines = originalContents.lines().filter(String::isNotEmpty)
        assertEquals(listOf(
            "\uFEFFSıra;Öğrenci No;Ad;Soyad;Tam Ad;Sınıf;Eğitim Yılı;Veli Adı;Veli Telefon;Veli E-Posta;Doğum Tarihi;Durum",
            "1;0021;Öykü;İnce;Öykü İnce;\"A;1\";2026-2027;Veli Örnek;05550000000;parent@test.invalid;2017-01-02;ACTIVE"
        ), lines)

        val markedStudent = student.copy(
            student_number = " \t=Etiket",
            class_name = "\u0000Sınıf 2",
            parent_phone = "+905550000000",
            parent_email = null
        )
        val updated = buildString { CsvExportHelper.writeStudentRoster(this, listOf(markedStudent)) }
        assertEquals(
            "1;'=Etiket;Öykü;İnce;Öykü İnce;'Sınıf 2;2026-2027;Veli Örnek;'+905550000000;-;2017-01-02;ACTIVE",
            updated.lines()[1]
        )
    }

    @Test
    fun repeatedExportNamesUseDifferentCacheFiles() {
        val filename = "SCS360_Ogrenci_Listesi_20261201_1200.csv"
        val first = CsvExportHelper.newExportFile(app, filename)
        val second = CsvExportHelper.newExportFile(app, filename)
        try {
            val exports = File(app.cacheDir, "exports").canonicalFile
            assertEquals(exports, first.canonicalFile.parentFile?.parentFile)
            assertEquals(exports, second.canonicalFile.parentFile?.parentFile)
            assertEquals(filename, first.name)
            assertEquals(filename, second.name)
            assertNotEquals(first.canonicalFile, second.canonicalFile)
            first.writeText("first synthetic roster")
            second.writeText("second synthetic roster")
            assertEquals("first synthetic roster", first.readText())
        } finally {
            first.delete()
            second.delete()
            first.parentFile?.delete()
            second.parentFile?.delete()
        }
    }

    @Test
    fun failedSharePreservesExistingClipboardAndDeletesUnsharedExport() {
        val exports = File(app.cacheDir, "exports")
        val before = exports.listFiles()?.toSet().orEmpty()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Test", "Önceki pano metni"))
        val unavailable = object : ContextWrapper(app) {
            override fun getPackageName(): String = "${BuildConfig.APPLICATION_ID}.test_unavailable"

            override fun startActivity(intent: Intent) {
                throw AssertionError("No share chooser should open without a provider")
            }
        }
        assertNull(app.packageManager.resolveContentProvider("${unavailable.packageName}.fileprovider", PackageManager.GET_META_DATA))

        CsvExportHelper.exportStudentsToCsv(unavailable, listOf(Student(first_name = "Öğrenci")))

        val failure = ShadowLog.getLogsForTag("CsvExportHelper").lastOrNull { it.msg == "CSV paylaşımı açılamadı" }
        assertTrue(failure?.throwable is IllegalArgumentException)
        assertEquals("Önceki pano metni", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertEquals(before, exports.listFiles()?.toSet().orEmpty())
    }

    @Test
    fun fileProviderManifestSharesOnlyTheExportsCacheDirectory() {
        app.resources.getXml(R.xml.file_paths).use { parser ->
            val tags = mutableListOf<Triple<String, String?, String?>>()
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) {
                    tags += Triple(parser.name, parser.getAttributeValue(null, "name"), parser.getAttributeValue(null, "path"))
                }
            }
            assertEquals(listOf(Triple("paths", null, null), Triple("cache-path", "cache_exports", "exports/")), tags)
        }
    }
}
