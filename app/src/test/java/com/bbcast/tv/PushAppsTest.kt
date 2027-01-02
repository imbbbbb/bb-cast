package com.bbcast.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 推送分包筛选、文件名清洗与已装应用校验单元测试 */
class PushAppsTest {
    @Test
    fun sanitizesAndClassifiesNames() {
        assertEquals("demo.apk", Pushes.sanitizeFileName("demo.apk.1"))
        assertEquals("bundle.apks", Pushes.sanitizeFileName("/tmp/bundle.apks(2)"))
        assertEquals("bundle.xapk", Pushes.sanitizeFileName("C:\\dl\\bundle.xapk.1"))
        assertEquals("iptv.m3u", Pushes.sanitizeFileName("../dir/iptv.m3u"))
        assertEquals("hidden.txt", Pushes.sanitizeFileName("..hidden.txt"))
        assertEquals("file", Pushes.sanitizeFileName("..."))
        assertEquals("a_b_c.json", Pushes.sanitizeFileName("a:b?c.json"))

        assertEquals(Pushes.Kind.APK, Pushes.classify("demo.apk"))
        assertEquals(Pushes.Kind.SPLIT, Pushes.classify("demo.apks"))
        assertEquals(Pushes.Kind.SPLIT, Pushes.classify("demo.XAPK"))
        assertEquals(Pushes.Kind.SPLIT, Pushes.classify("demo.apkm"))
        assertEquals(Pushes.Kind.FILE, Pushes.classify("iptv.m3u"))
        assertEquals(Pushes.Kind.FILE, Pushes.classify("archive.zip"))
    }

    @Test
    fun selectsMatchingSplitsByTvAbiOrder() {
        val tv64And32 = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        val tv32Only = listOf("armeabi-v7a", "armeabi")
        val tv64Only = listOf("arm64-v8a")

        val universal = listOf(
            Pushes.SplitPart("base.apk", emptyList()),
            Pushes.SplitPart("split_config.zh.apk", emptyList()),
            Pushes.SplitPart("split_config.arm64_v8a.apk", listOf("arm64-v8a")),
            Pushes.SplitPart("split_config.armeabi_v7a.apk", listOf("armeabi-v7a")),
        )

        // 64+32 位电视优先选 64 位原生分包，剔除 32 位分包
        val p64 = Pushes.selectSplits(universal, tv64And32) as Pushes.SplitPlan.Ready
        assertEquals(
            listOf("base.apk", "split_config.zh.apk", "split_config.arm64_v8a.apk"),
            p64.parts.map { it.entryName },
        )

        // 32 位电视仅保留 32 位原生分包，剔除 64 位分包
        val p32 = Pushes.selectSplits(universal, tv32Only) as Pushes.SplitPlan.Ready
        assertEquals(
            listOf("base.apk", "split_config.zh.apk", "split_config.armeabi_v7a.apk"),
            p32.parts.map { it.entryName },
        )

        // 仅含 64 位原生分包推给 32 位电视 -> 明确报 64 位不兼容
        val only64 = listOf(
            Pushes.SplitPart("base.apk", emptyList()),
            Pushes.SplitPart("split_config.arm64_v8a.apk", listOf("arm64-v8a")),
        )
        val fail64 = Pushes.selectSplits(only64, tv32Only) as Pushes.SplitPlan.Failed
        assertEquals(Msg(R.string.push_abi_64_on_32), fail64.reason)

        // 仅含 32 位原生分包推给纯 64 位电视 -> 明确报 32 位不兼容
        val only32 = listOf(
            Pushes.SplitPart("base.apk", emptyList()),
            Pushes.SplitPart("split_config.armeabi_v7a.apk", listOf("armeabi-v7a")),
        )
        val fail32 = Pushes.selectSplits(only32, tv64Only) as Pushes.SplitPlan.Failed
        assertEquals(Msg(R.string.push_abi_32_on_64), fail32.reason)

        // 空分包列表 -> 报无 APK
        val failEmpty = Pushes.selectSplits(emptyList(), tv64And32) as Pushes.SplitPlan.Failed
        assertEquals(Msg(R.string.push_split_empty), failEmpty.reason)
    }

    @Test
    fun validatesPackageNames() {
        assertTrue(Apps.validPkg("com.bbcast.tv"))
        assertTrue(Apps.validPkg("org.videolan.vlc_1"))
        assertFalse(Apps.validPkg("../etc/passwd"))
        assertFalse(Apps.validPkg("com.foo;rm -rf"))
        assertFalse(Apps.validPkg(""))

        assertTrue(Pushes.isPackageUrl("https://example.com/dl/app-1.0.apk"))
        assertTrue(Pushes.isPackageUrl("https://example.com/dl/bundle.apks?token=abc"))
        assertTrue(Pushes.isPackageUrl("http://192.168.1.2/foo.xapk"))
        assertFalse(Pushes.isPackageUrl("https://example.com/watch?v=123"))
        assertFalse(Pushes.isPackageUrl("not a url"))
    }
}
