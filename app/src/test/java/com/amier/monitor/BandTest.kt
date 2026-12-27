package com.amier.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BandTest {
    @Test fun earfcnKeBand() {
        assertEquals(1, lteBandOfEarfcn(300))
        assertEquals(3, lteBandOfEarfcn(1850))
        assertEquals(8, lteBandOfEarfcn(3500))
        assertEquals(40, lteBandOfEarfcn(38950))
        assertEquals(66, lteBandOfEarfcn(66786))
        assertNull(lteBandOfEarfcn(2700))
    }

    @Test fun namaSamaDenganBandMode() {
        assertEquals("FDD3", BandId(Rat.G4, 3).emLabel)
        assertEquals("TDD40", BandId(Rat.G4, 40).emLabel)
        assertEquals("N40", BandId(Rat.G5, 40).emLabel)
        assertEquals("B3", BandId(Rat.G4, 3).name)
        assertEquals("n78", BandId(Rat.G5, 78).name)
        assertEquals("1800 MHz", BandId(Rat.G4, 3).mhz)
        assertEquals("3500 MHz", BandId(Rat.G5, 78).mhz)
        assertEquals("TDD", BandId(Rat.G5, 40).duplex)
    }

    @Test fun skorDanWarna() {
        val bagus = List(5) { BandSample(-82, 18, -8) }
        val lemah = List(5) { BandSample(-118, -4, -19) }
        val goyang = listOf(-85, -105, -88, -110, -90).map { BandSample(it, 8, -12) }
        assertEquals(BandLevel.GOOD, bandLevel(bandScore(bagus)))
        assertEquals(BandLevel.BAD, bandLevel(bandScore(lemah)))
        // Sinyal naik-turun dinilai lebih rendah daripada sinyal rata dengan rata-rata sama.
        val rata = List(5) { BandSample(-96, 8, -12) }
        assertTrue(bandScore(goyang) < bandScore(rata))
        assertEquals(0, bandScore(emptyList()))
    }

    @Test fun pelacakDanRekomendasi() {
        val t = BandTracker()
        repeat(3) {
            t.add(
                listOf(
                    CellObs(BandId(Rat.G4, 3), true, BandSample(-90, 15)),
                    CellObs(BandId(Rat.G4, 3), false, BandSample(-80, 5)),
                    CellObs(BandId(Rat.G4, 1), false, BandSample(-115, -2)),
                    CellObs(BandId(Rat.G5, 40), false, BandSample(-88, 14)),
                ),
            )
        }
        val st = t.stats()
        assertEquals(3, st.size)
        val b3 = st.first { it.band.num == 3 && it.band.rat == Rat.G4 }
        assertEquals(-90, b3.rsrp) // sel terdaftar didahulukan dibanding tetangga lebih kuat
        assertTrue(b3.active)
        assertEquals(3, b3.samples)
        // n40 hanya menara sekitar (tidak aktif) → tidak direkomendasikan.
        assertEquals(setOf(BandId(Rat.G4, 3)), bestPerRat(st))
        // Band yang hilang lama dibuang.
        repeat(16) { t.add(listOf(CellObs(BandId(Rat.G4, 3), true, BandSample(-90, 15)))) }
        assertEquals(listOf(BandId(Rat.G4, 3)), t.stats().map { it.band })
    }

    @Test fun jangkar4GSelaluDipilih() {
        val t = BandTracker()
        repeat(3) {
            t.add(
                listOf(
                    CellObs(BandId(Rat.G4, 3), true, BandSample(-112, -2, -17)), // merah
                    CellObs(BandId(Rat.G4, 1), false, BandSample(-118, -4, -19)),
                    CellObs(BandId(Rat.G5, 1), false, BandSample(-90, 14, -10)),
                ),
            )
        }
        assertEquals(setOf(BandId(Rat.G4, 3)), bestPerRat(t.stats()))
        assertTrue(missingAnchor(listOf(BandId(Rat.G5, 1))))
        assertTrue(!missingAnchor(listOf(BandId(Rat.G5, 1), BandId(Rat.G4, 3))))
        assertTrue(!missingAnchor(listOf(BandId(Rat.G4, 3))))
    }

    @Test fun simpanPilihanDanCekLock() {
        val sel = setOf(BandId(Rat.G5, 1), BandId(Rat.G4, 3), BandId(Rat.G4, 40))
        assertEquals("4:3,4:40,5:1", encodeBands(sel))
        assertEquals(sel, decodeBands(encodeBands(sel)))
        assertTrue(decodeBands("").isEmpty())
        assertTrue(decodeBands("x:1,4:abc").isEmpty())

        fun stat(b: BandId, active: Boolean) = BandStat(b, active, -95, 5, 60, 5)
        val ok = lockCheck(sel, listOf(stat(BandId(Rat.G4, 3), true), stat(BandId(Rat.G4, 1), false)))
        assertEquals(LockCheck.Ok(listOf(BandId(Rat.G4, 3))), ok)
        val bad = lockCheck(sel, listOf(stat(BandId(Rat.G4, 1), true)))
        assertEquals(LockCheck.NotApplied(listOf(BandId(Rat.G4, 1))), bad)
        assertEquals(LockCheck.Unknown, lockCheck(sel, listOf(stat(BandId(Rat.G4, 3), false))))
        // Hanya 4G dikunci: band 5G aktif tidak dinilai.
        assertEquals(
            LockCheck.Ok(listOf(BandId(Rat.G4, 3))),
            lockCheck(setOf(BandId(Rat.G4, 3)), listOf(stat(BandId(Rat.G4, 3), true), stat(BandId(Rat.G5, 78), true))),
        )
        assertEquals(LockCheck.Unknown, lockCheck(emptySet(), listOf(stat(BandId(Rat.G4, 3), true))))
    }

    @Test fun nsaDisimpulkanDariBandDikunci() {
        val cells = listOf(CellObs(BandId(Rat.G4, 3), true, BandSample(-104)))
        val nsa = BandSample(-88, 21)
        // Satu band 5G dikunci → diasumsikan band itu (ditandai inferred = true).
        val one = withNsa(BandRead(cells, nsa, true), setOf(BandId(Rat.G4, 3), BandId(Rat.G5, 40)))
        assertEquals(CellObs(BandId(Rat.G5, 40), true, nsa, inferred = true), one.last())
        // Tidak/lebih dari satu band 5G dikunci → band tak dikenal (n?).
        val unk = withNsa(BandRead(cells, nsa, true), setOf(BandId(Rat.G5, 40), BandId(Rat.G5, 1)))
        assertTrue(unk.last().band.unknown)
        assertEquals("n?", unk.last().band.name)
        assertEquals(cells, withNsa(BandRead(cells, null, false), emptySet()))
        // 5G aktif tersimpulkan direkomendasikan; band tak dikenal tidak.
        val t = BandTracker()
        repeat(3) { t.add(one) }
        assertEquals(setOf(BandId(Rat.G4, 3), BandId(Rat.G5, 40)), bestPerRat(t.stats()))
        val u = BandTracker()
        repeat(3) { u.add(unk) }
        assertEquals(setOf(BandId(Rat.G4, 3)), bestPerRat(u.stats()))
        assertEquals(LockCheck.Ok(listOf(BandId(Rat.G4, 3))), lockCheck(setOf(BandId(Rat.G4, 3), BandId(Rat.G5, 1)), u.stats()))
        assertTrue(SUPPORTED_BANDS.contains(BandId(Rat.G5, 40)) && SUPPORTED_BANDS.size == 43)
    }

    @Test fun nsaCocokDenganMenara() {
        val cells = listOf(
            CellObs(BandId(Rat.G4, 3), true, BandSample(-104)),
            CellObs(BandId(Rat.G5, 1), false, BandSample(-99)),
            CellObs(BandId(Rat.G5, 40), false, BandSample(-95)),
        )
        val r = BandRead(cells, BandSample(-95, 15), true)
        assertEquals(NsaGuess(BandId(Rat.G5, 40), "cocok dengan sinyal 5G aktif"), nsaGuess(r, emptySet()))
        // Band dikunci didahulukan.
        assertEquals(BandId(Rat.G5, 1), nsaGuess(r, setOf(BandId(Rat.G5, 1)))?.band)
        // Dua menara sama kuat → tidak bisa ditebak.
        val dua = BandRead(cells + CellObs(BandId(Rat.G5, 78), false, BandSample(-96)), BandSample(-95), true)
        assertNull(nsaGuess(dua, emptySet()))
        assertNull(nsaGuess(BandRead(cells, null, false), emptySet()))
        // Hasil tebakan direkomendasikan.
        val t = BandTracker()
        repeat(3) { t.add(withNsa(r, emptySet())) }
        assertEquals(setOf(BandId(Rat.G4, 3), BandId(Rat.G5, 40)), bestPerRat(t.stats()))
    }

    @Test fun artiAngkaSinyal() {
        assertEquals(Grade.GOOD, metricOf("SS-RSRP")!!.grade(-88))
        assertEquals(Grade.MID, metricOf("RSRP")!!.grade(-102))
        assertEquals(Grade.BAD, metricOf("RSRP")!!.grade(-110))
        assertEquals(Grade.MID, metricOf("RSRQ")!!.grade(-12))
        assertEquals(Grade.GOOD, metricOf("SS-SINR")!!.grade(21))
        assertEquals(Grade.MID, metricOf("SNR")!!.grade(7))
        assertEquals(Grade.BAD, metricOf("SNR")!!.grade(-2))
        assertNull(metricOf("Lainnya"))
    }

    @Test fun petunjukBandMode() {
        val steps = bandModeSteps(listOf(BandId(Rat.G5, 40), BandId(Rat.G4, 40), BandId(Rat.G4, 3)))
        assertEquals(listOf("LTE Mode (4G): FDD3, TDD40", "NR Mode (5G): N40"), steps)
        assertTrue(bandModeSteps(emptyList()).isEmpty())
        assertEquals(
            listOf("LTE Mode (4G): FDD3", "NR Mode (5G): biarkan semua tercentang"),
            bandModeSteps(listOf(BandId(Rat.G4, 3))),
        )
    }

    @Test fun formatBandAktifDanCA() {
        fun st(b: BandId, active: Boolean) = BandStat(b, active, -90, 12, 70, 5)
        assertNull(formatActiveBands(listOf(st(BandId(Rat.G4, 3), false))))
        assertEquals("4G B3", formatActiveBands(listOf(st(BandId(Rat.G4, 3), true))))
        assertEquals(
            "4G+ B1+B3",
            formatActiveBands(listOf(st(BandId(Rat.G4, 3), true), st(BandId(Rat.G4, 1), true))),
        )
        assertEquals(
            "5G n40 · 4G+ B1+B3",
            formatActiveBands(
                listOf(st(BandId(Rat.G4, 3), true), st(BandId(Rat.G4, 1), true), st(BandId(Rat.G5, 40), true)),
            ),
        )
        assertEquals("5G band ? · 4G B3", formatActiveBands(listOf(st(BandId(Rat.G5, 0), true), st(BandId(Rat.G4, 3), true))))
    }

    @Test fun nrArfcnDanCegahFalsePositiveLock() {
        assertEquals(1, nrBandOfArfcn(426000))
        assertEquals(3, nrBandOfArfcn(368000))
        assertEquals(40, nrBandOfArfcn(468000))
        assertEquals(78, nrBandOfArfcn(632000))
        assertEquals(79, nrBandOfArfcn(700000))
        assertNull(nrBandOfArfcn(1000))

        // Sinyal 5G NSA yang nomor bandnya ditebak dari band dikunci tidak boleh memalsukan "Lock berhasil".
        val read = BandRead(listOf(CellObs(BandId(Rat.G4, 3), true, BandSample(-95))), BandSample(-88, 18), true)
        val t = BandTracker()
        repeat(3) { t.add(withNsa(read, setOf(BandId(Rat.G5, 40)))) }
        val stats = t.stats()
        assertTrue(stats.first { it.band == BandId(Rat.G5, 40) }.inferred)
        assertEquals(LockCheck.Unknown, lockCheck(setOf(BandId(Rat.G5, 40)), stats))
    }
}
