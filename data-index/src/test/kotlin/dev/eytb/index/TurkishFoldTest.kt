package dev.eytb.index

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

/**
 * Türkçe katlama testleri.
 *
 * Gerçek başlıklar üzerinden gidiyor: `unicode61`'in `ı ↔ i` eşlemesini atlaması,
 * Türkçe aramada en sık karşılaşılan sessiz hatadır.
 */
class TurkishFoldTest {

    @Test
    fun `noktasiz i ile yazilan arama noktali i ile bulusur`() {
        // Kılıç → kilic ; çocuk "kilic" yazdığında da bulmalı.
        assertEquals("kilic", TurkishFold.fold("Kılıç"))
        assertEquals("kilic", TurkishFold.fold("kilic"))
        assertEquals("kilic", TurkishFold.fold("KILIC"))
        assertEquals("kilic", TurkishFold.fold("KİLİÇ"))
    }

    @Test
    fun `turkce karakterler ascii karsiligina katlanir`() {
        assertAll(
            { assertEquals("sisli de bir gun", TurkishFold.fold("Şişli'de Bir Gün")) },
            { assertEquals("igdir", TurkishFold.fold("İĞDIR")) },
            { assertEquals("isik", TurkishFold.fold("IŞIK")) },
            { assertEquals("cguos", TurkishFold.fold("ÇĞÜÖŞ")) },
            { assertEquals("ogretmen", TurkishFold.fold("öğretmen")) },
        )
    }

    @Test
    fun `aksanli alinti harfler de duzlesir`() {
        assertEquals("kagit", TurkishFold.fold("kâğıt"))
        assertEquals("dini", TurkishFold.fold("dinî"))
    }

    @Test
    fun `cikti yalnizca ascii kucuk harf rakam ve bosluk icerir`() {
        val folded = TurkishFold.fold("Merhaba, Dünya! (2026) — %100 #etiket")

        assertEquals("merhaba dunya 2026 100 etiket", folded)
    }

    @Test
    fun `fts operatorleri metinden sizamaz`() {
        // Sorgu kurucusu bu metni FTS'e gömer; operatör karakterleri temizlenmeli.
        assertEquals("near", TurkishFold.fold("NEAR("))
        assertEquals("a b", TurkishFold.fold("a\"b*"))
        assertEquals("", TurkishFold.fold("\"*()-\""))
    }

    @Test
    fun `sorgu onek aramasina cevrilir`() {
        assertEquals("kilic*", TurkishFold.toMatchQuery("Kılıç"))
        assertEquals("sis* li*", TurkishFold.toMatchQuery("şiş li"))
    }

    @Test
    fun `sorguda AND gecmemeli cunku platform FTS4 onu operator saymaz`() {
        // Cihazda ölçüldü (2026-12-12, Android 16 / API 36, SQLite 3.50.6):
        //   MATCH 'kilic* AND baligi*'  →  0 sonuç
        //   MATCH 'kilic* baligi*'      →  1 sonuç
        // Android'in FTS4'ü SQLITE_ENABLE_FTS3_PARENTHESIS olmadan derlenmiş, yani
        // `AND` aranan düz bir kelime. Boşluk ise örtük AND demek.
        // Bu test o tuzağa geri dönülmesini engeller.
        val query = TurkishFold.toMatchQuery("kılıç balığı")

        assertEquals("kilic* baligi*", query)
        assertFalse(query!!.contains("AND"), "FTS4 sorgusunda AND kullanılamaz: $query")
    }

    @Test
    fun `tek karakterli parcalar ve bos sorgu calistirilmaz`() {
        assertNull(TurkishFold.toMatchQuery(""))
        assertNull(TurkishFold.toMatchQuery("   "))
        assertNull(TurkishFold.toMatchQuery("a"))
        // Tek harf atılır, kalan iki harfli parça kalır.
        assertEquals("ab*", TurkishFold.toMatchQuery("a ab"))
    }
}
