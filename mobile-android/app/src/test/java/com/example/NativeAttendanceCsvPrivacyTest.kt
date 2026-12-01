package com.example

import com.example.data.model.AttendanceRecord
import com.example.data.model.Student
import com.example.util.CsvExportHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeAttendanceCsvPrivacyTest {
    @Test
    fun attendanceCsvKeepsAttendanceFieldsAndOmitsHealthContactAndNotes() {
        val student = Student(
            id = "synthetic-student",
            student_number = "0021",
            class_name = "A;1",
            parent_name = "Sentetik veli",
            parent_phone = "00000000000"
        )
        val late = AttendanceRecord(
            student_id = student.id,
            student_name = "Öykü İnce",
            date = "2026-11-30",
            status = "LATE",
            check_in_time = "09:12",
            temperature_celsius = 39.1,
            note = "Sentetik yoklama notu"
        )
        val absent = AttendanceRecord(
            student_id = "unknown-student",
            student_name = " \t=Etiket",
            status = "ABSENT"
        )

        val csv = buildString {
            CsvExportHelper.writeAttendance(this, listOf(late, absent), listOf(student), "", "2026-12-01")
        }

        assertEquals(
            "\uFEFFSıra;Öğrenci No;Öğrenci Adı Soyadı;Sınıf;Tarih;Yoklama Durumu;Giriş Saati\n" +
                "1;0021;Öykü İnce;\"A;1\";2026-11-30;GEÇ GELDİ;09:12\n" +
                "2;-;'=Etiket;-;2026-12-01;GELMEDİ (DEVAMSIZ);-\n",
            csv
        )
    }
}
