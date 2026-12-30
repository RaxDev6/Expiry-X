package com.expiryx

import com.expiryx.scanner.BarcodeValidator
import com.expiryx.scanner.DateLabelRole
import com.expiryx.scanner.DuplicateScanGuard
import com.expiryx.scanner.ExpiryDateExtractor
import com.expiryx.scanner.ExtractionConfidence
import com.expiryx.scanner.IndianDateParser
import com.expiryx.scanner.LabelTextExtractor
import com.expiryx.scanner.OcrLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ScannerExtractionTest {

    @Test
    fun barcodeValidator_checksEan13Ean8UpcA() {
        assertTrue(BarcodeValidator.isValidEan13("8901030895555"))
        assertFalse(BarcodeValidator.isValidEan13("8901030895550"))
        assertTrue(BarcodeValidator.isValidEan8("96385074"))
        assertFalse(BarcodeValidator.isValidEan8("96385075"))
        assertTrue(BarcodeValidator.isValidUpcA("036000291452"))
        assertFalse(BarcodeValidator.isValidUpcA("036000291453"))
    }

    @Test
    fun barcodeValidator_parsesGs1ParenthesizedAndRaw() {
        val parsed = BarcodeValidator.parseBarcode(
            "(01)08901234567890(17)270800(11)260201(10)BATCH99",
            BarcodeValidator.FORMAT_DATA_MATRIX
        )
        assertEquals("8901234567890", parsed.gs1Gtin)
        assertEquals(LocalDate.of(2027, 8, 31), parsed.gs1ExpiryDate)
        assertEquals(LocalDate.of(2026, 2, 1), parsed.gs1ManufacturingDate)
        assertEquals("BATCH99", parsed.gs1BatchNumber)

        val raw = "01089010308955551727022810LOT42"
        val rawParsed = BarcodeValidator.parseBarcode(raw, BarcodeValidator.FORMAT_DATA_MATRIX)
        assertEquals("8901030895555", rawParsed.gs1Gtin)
        assertEquals(LocalDate.of(2027, 2, 28), rawParsed.gs1ExpiryDate)
        assertEquals("LOT42", rawParsed.gs1BatchNumber)
    }

    @Test
    fun indianDateParser_handlesFormatsAndRejectsInvalidDates() {
        assertEquals(
            LocalDate.of(2027, 8, 15),
            IndianDateParser.parseAllDates("15/08/2027", preferEndOfMonth = true).first().date
        )
        assertEquals(
            LocalDate.of(2027, 3, 3),
            IndianDateParser.parseAllDates("03-MAR-27", preferEndOfMonth = true).first().date
        )
        assertEquals(
            LocalDate.of(2026, 12, 31),
            IndianDateParser.parseAllDates("12/2026", preferEndOfMonth = true).first().date
        )
        assertEquals(
            LocalDate.of(2026, 12, 1),
            IndianDateParser.parseAllDates("12/2026", preferEndOfMonth = false).first().date
        )
        assertEquals(
            LocalDate.of(2027, 5, 31),
            IndianDateParser.parseAllDates("MAY 2027", preferEndOfMonth = true).first().date
        )
        // OCR character glitch repair inside numeric date
        assertEquals(
            LocalDate.of(2027, 10, 20),
            IndianDateParser.parseAllDates("2O/1O/2O27", preferEndOfMonth = true).first().date
        )
        // Invalid calendar dates rejected
        assertTrue(IndianDateParser.parseAllDates("31/02/2026", preferEndOfMonth = true).isEmpty())
        assertTrue(IndianDateParser.parseAllDates("13/13/2026", preferEndOfMonth = true).isEmpty())
        // Decimal prices must NOT be misinterpreted as MM.YY unlabeled dates
        assertTrue(IndianDateParser.parseAllDates("MRP Rs. 10.26", preferEndOfMonth = true).isEmpty())
    }

    @Test
    fun expiryExtractor_separatesMfgAndExpStrictly() {
        val lines = listOf(
            OcrLine("PKD 12/03/2026 USE BY 11/03/2027")
        )
        val result = ExpiryDateExtractor.extract(lines, today = LocalDate.of(2026, 6, 1))
        assertEquals(LocalDate.of(2026, 3, 12), result.mfgCandidate?.date)
        assertEquals(LocalDate.of(2027, 3, 11), result.expiryCandidate?.date)
        assertNull(result.dateConflictWarning)
    }

    @Test
    fun expiryExtractor_neverPromotesMfgOnlyOrUnlabeledDateToExpiry() {
        val mfgOnly = ExpiryDateExtractor.extract(
            listOf(OcrLine("PKD: 05/2026")),
            today = LocalDate.of(2026, 6, 1)
        )
        assertEquals(LocalDate.of(2026, 5, 1), mfgOnly.mfgCandidate?.date)
        assertNull(mfgOnly.expiryCandidate)
        assertTrue(mfgOnly.needsExpiryLabelConfirmation)

        val unlabeled = ExpiryDateExtractor.extract(
            listOf(OcrLine("15/08/2027")),
            today = LocalDate.of(2026, 6, 1)
        )
        assertNull(unlabeled.expiryCandidate)
        assertEquals(1, unlabeled.unlabeledCandidates.size)
        assertEquals(DateLabelRole.UNLABELED, unlabeled.unlabeledCandidates.first().role)
    }

    @Test
    fun expiryExtractor_computesFssaiShelfLifeFromPkd() {
        val lines = listOf(
            OcrLine("PKD: 10/01/2026"),
            OcrLine("BEST BEFORE 6 MONTHS FROM PACKAGING")
        )
        val result = ExpiryDateExtractor.extract(lines, today = LocalDate.of(2026, 2, 1))
        assertEquals(LocalDate.of(2026, 1, 10), result.mfgCandidate?.date)
        assertEquals(LocalDate.of(2026, 7, 10), result.expiryCandidate?.date)
        assertTrue(result.expiryCandidate?.isComputedFromShelfLife == true)
    }

    @Test
    fun expiryExtractor_flagsInvertedDatesWithoutSwapping() {
        val lines = listOf(
            OcrLine("MFG: 06/2027"),
            OcrLine("EXP: 01/2026")
        )
        val result = ExpiryDateExtractor.extract(lines, today = LocalDate.of(2026, 2, 1))
        assertEquals(LocalDate.of(2027, 6, 1), result.mfgCandidate?.date)
        assertEquals(LocalDate.of(2026, 1, 31), result.expiryCandidate?.date)
        assertNotNull(result.dateConflictWarning)
        assertEquals(ExtractionConfidence.LOW, result.expiryCandidate?.confidence)
    }

    @Test
    fun labelExtractor_extractsNameBrandMrpBatchAndDates() {
        val lines = listOf(
            OcrLine("AMUL", top = 10f, bottom = 56f, left = 20f, right = 140f),
            OcrLine("Taaza Toned Milk", top = 62f, bottom = 112f, left = 20f, right = 340f),
            OcrLine("M.R.P. Rs. 54.00 (incl. of all taxes)", top = 140f, bottom = 165f),
            OcrLine("B.NO: TZ2026A", top = 175f, bottom = 198f),
            OcrLine("PKD: 12/06/26  EX: 12/12/26", top = 205f, bottom = 230f)
        )
        val extracted = LabelTextExtractor.extract(lines, today = LocalDate.of(2026, 6, 15))
        assertEquals("Amul", extracted.brand)
        assertEquals("Taaza Toned Milk", extracted.productName)
        assertEquals("54", extracted.mrp)
        assertEquals("TZ2026A", extracted.batchNumber)
        assertEquals(LocalDate.of(2026, 6, 12), extracted.manufacturingDate)
        assertEquals(LocalDate.of(2026, 12, 12), extracted.expiryDate)
    }

    @Test
    fun duplicateScanGuard_requiresTwoReadsFor1DAndDebounces() {
        val guard = DuplicateScanGuard(required1DConfirmations = 2, cooldownMillis = 2_000L)
        val ean = BarcodeValidator.parseBarcode("8901030895555", BarcodeValidator.FORMAT_EAN_13)

        assertFalse(guard.shouldAcceptBarcode(ean, nowMillis = 1_000L))
        assertTrue(guard.shouldAcceptBarcode(ean, nowMillis = 1_200L))
        assertFalse(guard.shouldAcceptBarcode(ean, nowMillis = 2_000L))
        assertTrue(guard.shouldAcceptBarcode(ean, nowMillis = 3_500L))

        val qr = BarcodeValidator.parseBarcode("EXPIRYX-QR-1", BarcodeValidator.FORMAT_QR_CODE)
        assertTrue(guard.shouldAcceptBarcode(qr, nowMillis = 3_600L))
    }

    @Test
    fun labelExtractor_extractsNetQuantityCategoryAndConfidenceScore() {
        val lines = listOf(
            OcrLine("AMUL", top = 10f, bottom = 56f, left = 20f, right = 140f),
            OcrLine("Taaza Toned Milk", top = 62f, bottom = 112f, left = 20f, right = 340f),
            OcrLine("Net Qty: 1 L", top = 120f, bottom = 142f),
            OcrLine("EXP: 18/12/2026", top = 150f, bottom = 174f)
        )
        val extracted = LabelTextExtractor.extract(lines, today = LocalDate.of(2026, 6, 15))
        assertEquals("1 L", extracted.netQuantity)
        assertEquals("L", extracted.netQuantityUnit)
        assertEquals("Beverages", extracted.suggestedCategory)
        assertTrue(extracted.overallConfidenceScore > 0.65f)
    }

    @Test
    fun labelExtractor_flagsAmbiguousDatesAndBestBefore() {
        val lines = listOf(
            OcrLine("Parle-G Biscuits"),
            OcrLine("Net Wt 250 g"),
            OcrLine("BEST BEFORE 04/08/2027")
        )
        val extracted = LabelTextExtractor.extract(lines, today = LocalDate.of(2026, 6, 15))
        assertEquals("250 g", extracted.netQuantity)
        assertEquals("Food", extracted.suggestedCategory)
        assertEquals(LocalDate.of(2027, 8, 4), extracted.bestBeforeDate)
        assertEquals(ExtractionConfidence.MEDIUM, extracted.expiryConfidence)
    }
}
