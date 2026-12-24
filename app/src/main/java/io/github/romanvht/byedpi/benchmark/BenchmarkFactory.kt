package io.github.romanvht.byedpi.benchmark

import io.github.romanvht.byedpi.R

internal data class FactoryBenchmark(val id: String, val title: Int, val asset: String? = null, val gap: Int? = null)

internal val factoryBenchmarks = listOf(
    FactoryBenchmark("BT01", R.string.r8_bt01, "BT01_1829_Foundation.netest"),
    FactoryBenchmark("BT01B", R.string.r8_bt01b, "BT01B_1829_Capability_Guard.netest"),
    FactoryBenchmark("BT02", R.string.r8_bt02, "03_Monitor_Live.netest", R.string.r8_gap_route),
    FactoryBenchmark("BT03", R.string.r8_bt03, "BT03_R7_1_Local_Worker.netest", R.string.r8_gap_external),
    FactoryBenchmark("BT04", R.string.r8_bt04, "BT04_R10_Research_Loopback.netest", R.string.r8_gap_external),
    FactoryBenchmark("BT05", R.string.r8_bt05, gap = R.string.r8_gap_research),
    FactoryBenchmark("BT06", R.string.r8_bt06, gap = R.string.r8_gap_research),
    FactoryBenchmark("BT07", R.string.r8_bt07, "BT07_R10_Adaptive_Memory.netest", R.string.r8_gap_memory),
    FactoryBenchmark("BT08", R.string.r8_bt08, gap = R.string.r8_gap_route),
    FactoryBenchmark("BT09", R.string.r8_bt09, gap = R.string.r8_gap_dns),
    FactoryBenchmark("BT10", R.string.r8_bt10, "BT10_R10_Paired_Contract.netest", R.string.r8_gap_paired),
    FactoryBenchmark("BT11", R.string.r8_bt11, gap = R.string.r8_gap_migration),
    FactoryBenchmark("BT12", R.string.r8_bt12, "BT12_R7_1_Recovery.netest", R.string.r8_gap_faults),
    FactoryBenchmark("BT13", R.string.r8_bt13, gap = R.string.r8_gap_endurance),
    FactoryBenchmark("BT14", R.string.r8_bt14, "BT14_R9_Worker_Isolation.netest", R.string.r8_gap_scaling),
    FactoryBenchmark("BT14-M", R.string.r10_bt14_manual, "BT14_R10_Manual.netest"),
    FactoryBenchmark("BT15", R.string.r8_bt15, "BT15_R10_Evolution_Expanded.netest", R.string.r8_gap_cognitive),
    FactoryBenchmark("BT16", R.string.r8_bt16, "BT16_R9_Journal.netest", R.string.r8_gap_regression),
    FactoryBenchmark("BT17", R.string.r10_catalog_youtube, "BT17_R10_Catalog_Audit.netest"),
    FactoryBenchmark("BT17-T", R.string.r10_catalog_telegram, "BT17_T_R10_Catalog_Audit.netest"),
    FactoryBenchmark("BT17-D", R.string.r10_catalog_discord, "BT17_D_R10_Catalog_Audit.netest"),
    FactoryBenchmark("BT18", R.string.r10_bt18_nonce, "BT18_R10_Local_Nonce.netest"),
    FactoryBenchmark("BT19", R.string.r11_bt19_text, "BT19_Local_Text.netest"),
    FactoryBenchmark("BT20", R.string.r11_bt20_image, "BT20_Local_Image.netest"),
    FactoryBenchmark("BT21", R.string.local_transfer_title, "BT21_Local_Transfer.netest"),
    FactoryBenchmark("MORPHE-CAL", R.string.r11_owner_playback_title, "05_Morphe_Calibration.netest"),
)
