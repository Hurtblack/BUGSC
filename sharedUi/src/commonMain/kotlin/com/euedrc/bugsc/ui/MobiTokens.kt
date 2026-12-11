package com.euedrc.bugsc.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 改版设计 token，与 design-preview/css/app.css 一一对应。
 * 颜色分工：青 = 结构与交互，琥珀 = 注意与选中，绿 = 正常，红 = 关闭/错误。
 */
object Mobi {
    // 底与面：三层色调抬升
    val Bg0 = Color(0xFF05090F)
    val S1 = Color(0xFF0F1A25)
    val S2 = Color(0xFF152331)
    val S3 = Color(0xFF1B2D3F)
    val Line = Color(0x1F94C4E0)
    val Line2 = Color(0x3394C4E0)
    val Hi = Color(0x0FFFFFFF)

    // 强调色
    val Cyan = Color(0xFF21D4FF)
    val Cyan2 = Color(0xFF5DE7FF)
    val CyanDim = Color(0xFF16A3C7)
    val Ink = Color(0xFF001119)
    val Amber = Color(0xFFFF9A3C)
    val Green = Color(0xFF4ADE80)
    val Red = Color(0xFFFF5C74)

    // 文字三级
    val T1 = Color(0xFFE9F2F7)
    val T2 = Color(0xFF9DB2C0)
    val T3 = Color(0xFF6F8799)

    // 状态小签
    val PillRedText = Color(0xFFFF8A9A)
    val PillRedBg = Color(0x26FF5C74)
    val PillGreenText = Color(0xFF6FE8A0)
    val PillGreenBg = Color(0x244ADE80)
    val PillAmberText = Color(0xFFFFB067)
    val PillAmberBg = Color(0x26FF9A3C)
    val PillCyanBg = Color(0x2121D4FF)
    val PillMutedBg = Color(0x1A94C4E0)

    // 机库灯
    val LampGreen = Color(0xFF5FE39A)
    val LampRed = Color(0xFFFF6B81)
    val LampGray = Color(0xFF6F8799)

    // 面与描边
    val SurfaceTop = Color(0xDB152331)
    val SurfaceBottom = Color(0xE60F1A25)
    val TileTop = Color(0x2921D4FF)
    val TileBottom = Color(0x0D21D4FF)
    val TileStroke = Color(0x2921D4FF)
    val PressedRow = Color(0x1221D4FF)
    val CellFill = Color(0x09FFFFFF)

    // 尺寸
    val RoundedLg = 16.dp
    val RoundedMd = 12.dp
    val RoundedSm = 10.dp
    val PagePadding = 16.dp
    val Gap = 10.dp
}

/** 图标规格：视口边长、描边宽度（0 = 填充）、路径。路径取自 design-preview/js/icons.js。 */
data class MobiIconSpec(val vb: Float, val stroke: Float, val d: String)

object MobiIcons {
    private val all = mapOf(
        "build" to MobiIconSpec(24f, 0f, "M22.7 19l-9.1-9.1c.9-2.3.4-5-1.5-6.9-2-2-5-2.4-7.4-1.3L9 6 6 9 1.6 4.7C.4 7.1.9 10.1 2.9 12.1c1.9 1.9 4.6 2.4 6.9 1.5l9.1 9.1c.4.4 1 .4 1.4 0l2.3-2.3c.5-.4.5-1.1.1-1.4z"),
        "article" to MobiIconSpec(24f, 0f, "M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-5 14H7v-2h7v2zm3-4H7v-2h10v2zm0-4H7V7h10v2z"),
        "search" to MobiIconSpec(24f, 0f, "M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z"),
        "person" to MobiIconSpec(24f, 0f, "M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z"),
        "chevron" to MobiIconSpec(24f, 0f, "M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z"),
        "back" to MobiIconSpec(24f, 0f, "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"),
        "refresh" to MobiIconSpec(24f, 0f, "M17.65 6.35C16.2 4.9 14.21 4 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08c-.82 2.33-3.04 4-5.65 4-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z"),
        "close" to MobiIconSpec(24f, 0f, "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"),
        "check" to MobiIconSpec(24f, 0f, "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"),
        "open" to MobiIconSpec(24f, 0f, "M19 19H5V5h7V3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z"),
        "arrow" to MobiIconSpec(24f, 0f, "M12 4l-1.41 1.41L16.17 11H4v2h12.17l-5.58 5.59L12 20l8-8z"),
        "tune" to MobiIconSpec(24f, 0f, "M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z"),
        "share" to MobiIconSpec(24f, 0f, "M18 16.08c-.76 0-1.44.3-1.96.77L8.91 12.7c.05-.23.09-.46.09-.7s-.04-.47-.09-.7l7.05-4.11c.54.5 1.25.81 2.04.81 1.66 0 3-1.34 3-3s-1.34-3-3-3-3 1.34-3 3c0 .24.04.47.09.7L8.04 9.81C7.5 9.31 6.79 9 6 9c-1.66 0-3 1.34-3 3s1.34 3 3 3c.79 0 1.5-.31 2.04-.81l7.12 4.16c-.05.21-.08.43-.08.65 0 1.61 1.31 2.92 2.92 2.92s2.92-1.31 2.92-2.92-1.31-2.92-2.92-2.92z"),
        "bell" to MobiIconSpec(24f, 0f, "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"),
        "clock" to MobiIconSpec(24f, 0f, "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z"),
        "copy" to MobiIconSpec(24f, 0f, "M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z"),
        "cart" to MobiIconSpec(24f, 0f, "M7 18c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zM1 2v2h2l3.6 7.59-1.35 2.45c-.16.28-.25.61-.25.96 0 1.1.9 2 2 2h12v-2H7.42c-.14 0-.25-.11-.25-.25l.03-.12.9-1.63h7.45c.75 0 1.41-.41 1.75-1.03l3.58-6.49c.08-.14.12-.31.12-.48 0-.55-.45-1-1-1H5.21l-.94-2H1zm16 16c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z"),
        "history" to MobiIconSpec(24f, 0f, "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z"),
        "doc" to MobiIconSpec(24f, 0f, "M14 2H6c-1.1 0-1.99.9-1.99 2L4 20c0 1.1.89 2 2 2h12c1.1 0 2-.9 2-2V8l-6-6zm2 16H8v-2h8v2zm0-4H8v-2h8v2zm-3-5V3.5L18.5 9H13z"),
        "shield" to MobiIconSpec(24f, 0f, "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4z"),
        "place" to MobiIconSpec(24f, 0f, "M12 2C8.13 2 5 5.13 5 9c0 5.25 7 13 7 13s7-7.75 7-13c0-3.87-3.13-7-7-7zm0 9.5c-1.38 0-2.5-1.12-2.5-2.5s1.12-2.5 2.5-2.5 2.5 1.12 2.5 2.5-1.12 2.5-2.5 2.5z"),
        "calendar" to MobiIconSpec(24f, 0f, "M19 3h-1V1h-2v2H8V1H6v2H5c-1.11 0-1.99.9-1.99 2L3 19c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm0 16H5V8h14v11zM7 10h5v5H7z"),
        "info" to MobiIconSpec(24f, 0f, "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-6h2v6zm0-8h-2V7h2v2z"),
        "warning" to MobiIconSpec(24f, 0f, "M1 21h22L12 2 1 21zm12-3h-2v-2h2v2zm0-4h-2v-4h2v4z"),
        "send" to MobiIconSpec(24f, 0f, "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z"),
        "link" to MobiIconSpec(24f, 0f, "M3.9 12c0-1.71 1.39-3.1 3.1-3.1h4V7H7c-2.76 0-5 2.24-5 5s2.24 5 5 5h4v-1.9H7c-1.71 0-3.1-1.39-3.1-3.1zM8 13h8v-2H8v2zm9-6h-4v1.9h4c1.71 0 3.1 1.39 3.1 3.1s-1.39 3.1-3.1 3.1h-4V17h4c2.76 0 5-2.24 5-5s-2.24-5-5-5z"),
        "download" to MobiIconSpec(24f, 0f, "M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z"),
        "image" to MobiIconSpec(24f, 0f, "M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z"),
        "more" to MobiIconSpec(24f, 0f, "M6 10c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm12 0c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm-6 0c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z"),
        "star" to MobiIconSpec(24f, 0f, "M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z"),
        "sparkles" to MobiIconSpec(24f, 0f, "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z"),
        "flag" to MobiIconSpec(24f, 0f, "M14.4 6L14 4H5v17h2v-7h5.6l.4 2h7V6z"),
        "box" to MobiIconSpec(24f, 0f, "M20 2H4c-1 0-2 .9-2 2v3.01c0 .72.43 1.34 1 1.69V20c0 1.1 1.1 2 2 2h14c.9 0 2-.9 2-2V8.7c.57-.35 1-.97 1-1.69V4c0-1-.9-2-2-2zm-5 12H9v-2h6v2zm5-7H4V4h16v3z"),
        "tool_wb" to MobiIconSpec(24f, 0f, "M13,2L4,14h7l-1,8 9,-12h-7z"),
        "tool_timer" to MobiIconSpec(24f, 0f, "M9,2h6v2H9zM11,7h2v6l4,2 -1,1.7 -5,-2.7zM12,5a8,8 0,1 0,0 16,8 8,0 0,0 0,-16M12,19a6,6 0,1 1,0 -12,6 6,0 0,1 0,12"),
        "tool_repair" to MobiIconSpec(24f, 0f, "M14.7,6.3a5,5 0,0 0,-6.4 6.4L3,18l3,3 5.3,-5.3a5,5 0,0 0,6.4 -6.4l-3,3 -3,-3z"),
        "tool_external" to MobiIconSpec(24f, 0f, "M14,3h7v7h-2V6.4l-8.3,8.3 -1.4,-1.4L17.6,5H14zM5,5h6v2H7v10h10v-4h2v6H5z"),
        "tool_bug" to MobiIconSpec(24f, 0f, "M14,6h-4V4h4v2M17,8h2v2h-2v2h2v2h-2v1c0,1.1 -0.9,2 -2,2h-1v3h-2v-3h-1v3H9v-3H8c-1.1,0 -2,-0.9 -2,-2v-1H4v-2h2v-2H4V8h2.3C7,6.8 8.4,6 10,6h4c1.6,0 3,0.8 3.7,2M9,10v4h6v-4z"),
        "hud_module" to MobiIconSpec(24f, 0f, "M5,3h11l3,3v15H5zM7,5v14h10V7.2L14.8,5zM9,9h6v2H9zM9,13h6v2H9z"),
        "chat" to MobiIconSpec(24f, 0f, "M4,5.5C4,4.67 4.67,4 5.5,4h13C19.33,4 20,4.67 20,5.5v9C20,15.33 19.33,16 18.5,16H9.2l-3.65,3.22C4.93,19.77 4,19.33 4,18.5v-13ZM7,8c-0.55,0 -1,0.45 -1,1s0.45,1 1,1h10c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1H7ZM7,12c-0.55,0 -1,0.45 -1,1s0.45,1 1,1h6c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1H7Z"),
        "add" to MobiIconSpec(24f, 0f, "M19,13H13V19H11V13H5V11H11V5H13V11H19V13Z"),
        "minus" to MobiIconSpec(24f, 0f, "M19,13H5V11H19V13Z"),
        "chevdown" to MobiIconSpec(24f, 0f, "M7.41,8.59L12,13.17L16.59,8.58L18,10L12,16L6,10Z"),
        "query_blueprint" to MobiIconSpec(32f, 1.8f, "M16,2L28,9L28,23L16,30L4,23L4,9ZM16,2L16,16M4,9L16,16L28,9M16,16L16,30"),
        "query_mission" to MobiIconSpec(32f, 1.8f, "M16,3a13,13 0,1 0,0 26a13,13 0,1 0,0 -26M16,8a8,8 0,1 0,0 16a8,8 0,1 0,0 -16M16,13a3,3 0,1 0,0 6a3,3 0,1 0,0 -6M16,1L16,6M16,26L16,31"),
        "query_ship" to MobiIconSpec(32f, 0f, "M28,3C20,4 14,9 10,15L4,16L1,20L9,21L11,23L12,31L16,28L17,22C23,18 28,11 29,4ZM20,9a2,2 0,1 1,0 4a2,2 0,1 1,0 -4M7,24L3,28L9,26Z"),
        "query_wikelo" to MobiIconSpec(32f, 1.8f, "M16,2L27,8L27,24L16,30L5,24L5,8ZM16,7L22,11L16,15L10,11ZM10,20L16,16L22,20L16,25Z"),
        "query_market" to MobiIconSpec(32f, 2f, "M2,5L6,5L9,21L25,21L29,9L8,9M11,27a2,2 0,1 0,0.1 0M24,27a2,2 0,1 0,0.1 0"),
        "query_inventory" to MobiIconSpec(32f, 1.8f, "M3,9L16,2L29,9L16,16ZM3,9L3,23L16,30L16,16M29,9L29,23L16,30M9,6L22,13L22,20"),
        "query_mining" to MobiIconSpec(32f, 0f, "M8,2L18,4L23,11L30,16L25,27L15,30L4,24L2,13ZM8,4L5,13L12,17L18,5ZM6,23L15,28L13,18L4,14ZM15,18L16,28L24,25L28,17L22,13Z"),
        "query_search" to MobiIconSpec(24f, 2f, "M10.5,4a6.5,6.5 0,1 0,0 13a6.5,6.5 0,1 0,0 -13M15.2,15.2L21,21"),
        "citizen" to MobiIconSpec(54f, 0f, "M27,2 L44,46 L27,37 L10,46 Z M27,8 L27,33 L16,39 Z M30,10 L39,39 L30,34 Z"),
    )

    fun get(name: String): MobiIconSpec? = all[name]
}
