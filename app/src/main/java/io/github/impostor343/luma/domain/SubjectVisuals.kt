package io.github.impostor343.luma.domain

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Biotech
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PrecisionManufacturing
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector

data class SubjectIconOption(
    val key: String,
    val label: String,
    val icon: ImageVector?,
    val widgetGlyph: String,
    val category: String = "Core"
)

/**
 * Shared visual catalog for Subject icons, background/accent colors, and icon/text colors.
 * Used consistently across Subject Editor, College Cards, Subject Study Vault, and Subjects Grid Widget.
 * All icons with a non-null [icon] are rendered directly from their exact ImageVector paths on home-screen widgets.
 */
object SubjectVisuals {

    val iconCategories: List<String> = listOf(
        "All", "Academic", "Tech", "Science", "Creative", "Life"
    )

    val iconOptions: List<SubjectIconOption> = listOf(
        // Core / Initials
        SubjectIconOption(key = "", label = "Initials", icon = null, widgetGlyph = "", category = "Academic"),
        // Academic & Humanities
        SubjectIconOption(key = "book", label = "Book", icon = Icons.Rounded.AutoStories, widgetGlyph = "BK", category = "Academic"),
        SubjectIconOption(key = "notes", label = "Notes", icon = Icons.AutoMirrored.Rounded.MenuBook, widgetGlyph = "NT", category = "Academic"),
        SubjectIconOption(key = "writing", label = "Writing", icon = Icons.Rounded.EditNote, widgetGlyph = "WR", category = "Academic"),
        SubjectIconOption(key = "docs", label = "Docs", icon = Icons.Rounded.Description, widgetGlyph = "DOC", category = "Academic"),
        SubjectIconOption(key = "folder", label = "Folder", icon = Icons.Rounded.Folder, widgetGlyph = "DIR", category = "Academic"),
        SubjectIconOption(key = "math", label = "Math", icon = Icons.Rounded.Functions, widgetGlyph = "∑", category = "Academic"),
        SubjectIconOption(key = "calc", label = "Calc", icon = Icons.Rounded.Calculate, widgetGlyph = "±", category = "Academic"),
        SubjectIconOption(key = "history", label = "History", icon = Icons.Rounded.HistoryEdu, widgetGlyph = "HIS", category = "Academic"),
        SubjectIconOption(key = "language", label = "Language", icon = Icons.Rounded.Translate, widgetGlyph = "LNG", category = "Academic"),
        SubjectIconOption(key = "law", label = "Law", icon = Icons.Rounded.Gavel, widgetGlyph = "LAW", category = "Academic"),
        SubjectIconOption(key = "finance", label = "Finance", icon = Icons.Rounded.AccountBalance, widgetGlyph = "FIN", category = "Academic"),
        SubjectIconOption(key = "economics", label = "Trends", icon = Icons.AutoMirrored.Rounded.TrendingUp, widgetGlyph = "ECO", category = "Academic"),
        SubjectIconOption(key = "slides", label = "Slides", icon = Icons.Rounded.Slideshow, widgetGlyph = "PPT", category = "Academic"),
        SubjectIconOption(key = "bookmark", label = "Bookmark", icon = Icons.Rounded.Bookmark, widgetGlyph = "BM", category = "Academic"),
        // Tech & Engineering
        SubjectIconOption(key = "code", label = "Code", icon = Icons.Rounded.Code, widgetGlyph = "</>", category = "Tech"),
        SubjectIconOption(key = "terminal", label = "Terminal", icon = Icons.Rounded.Terminal, widgetGlyph = ">_", category = "Tech"),
        SubjectIconOption(key = "cpu", label = "Systems", icon = Icons.Rounded.Memory, widgetGlyph = "CPU", category = "Tech"),
        SubjectIconOption(key = "database", label = "Data", icon = Icons.Rounded.Storage, widgetGlyph = "DB", category = "Tech"),
        SubjectIconOption(key = "network", label = "Network", icon = Icons.Rounded.Hub, widgetGlyph = "NET", category = "Tech"),
        SubjectIconOption(key = "cloud", label = "Cloud", icon = Icons.Rounded.Cloud, widgetGlyph = "CLD", category = "Tech"),
        SubjectIconOption(key = "security", label = "Security", icon = Icons.Rounded.Security, widgetGlyph = "SEC", category = "Tech"),
        SubjectIconOption(key = "analytics", label = "Analytics", icon = Icons.Rounded.Analytics, widgetGlyph = "BI", category = "Tech"),
        SubjectIconOption(key = "ai", label = "AI", icon = Icons.Rounded.AutoAwesome, widgetGlyph = "AI", category = "Tech"),
        SubjectIconOption(key = "robot", label = "Robotics", icon = Icons.Rounded.SmartToy, widgetGlyph = "BOT", category = "Tech"),
        SubjectIconOption(key = "layers", label = "Stack", icon = Icons.Rounded.Layers, widgetGlyph = "STK", category = "Tech"),
        SubjectIconOption(key = "web", label = "Web", icon = Icons.Rounded.Language, widgetGlyph = "WEB", category = "Tech"),
        SubjectIconOption(key = "gear", label = "Tools", icon = Icons.Rounded.Settings, widgetGlyph = "OPS", category = "Tech"),
        SubjectIconOption(key = "engineering", label = "Mech", icon = Icons.Rounded.PrecisionManufacturing, widgetGlyph = "ME", category = "Tech"),
        SubjectIconOption(key = "construction", label = "Build", icon = Icons.Rounded.Construction, widgetGlyph = "CIV", category = "Tech"),
        SubjectIconOption(key = "architecture", label = "Arch", icon = Icons.Rounded.Architecture, widgetGlyph = "ARC", category = "Tech"),
        // Science & Energy
        SubjectIconOption(key = "science", label = "Science", icon = Icons.Rounded.Science, widgetGlyph = "SCI", category = "Science"),
        SubjectIconOption(key = "lab", label = "Bio/Lab", icon = Icons.Rounded.Biotech, widgetGlyph = "LAB", category = "Science"),
        SubjectIconOption(key = "bolt", label = "Electric", icon = Icons.Rounded.Bolt, widgetGlyph = "⚡", category = "Science"),
        SubjectIconOption(key = "globe", label = "Theory", icon = Icons.Rounded.Public, widgetGlyph = "GLB", category = "Science"),
        SubjectIconOption(key = "eco", label = "Eco", icon = Icons.Rounded.Eco, widgetGlyph = "ECO", category = "Science"),
        SubjectIconOption(key = "rocket", label = "Aero", icon = Icons.Rounded.RocketLaunch, widgetGlyph = "SKY", category = "Science"),
        SubjectIconOption(key = "mind", label = "Psych", icon = Icons.Rounded.Psychology, widgetGlyph = "PSY", category = "Science"),
        SubjectIconOption(key = "idea", label = "Ideas", icon = Icons.Rounded.Lightbulb, widgetGlyph = "IQ", category = "Science"),
        // Creative & Media
        SubjectIconOption(key = "design", label = "Design", icon = Icons.Rounded.Brush, widgetGlyph = "UI", category = "Creative"),
        SubjectIconOption(key = "palette", label = "Art", icon = Icons.Rounded.ColorLens, widgetGlyph = "ART", category = "Creative"),
        SubjectIconOption(key = "music", label = "Music", icon = Icons.Rounded.MusicNote, widgetGlyph = "♫", category = "Creative"),
        SubjectIconOption(key = "camera", label = "Photo", icon = Icons.Rounded.CameraAlt, widgetGlyph = "CAM", category = "Creative"),
        SubjectIconOption(key = "video", label = "Video", icon = Icons.Rounded.Videocam, widgetGlyph = "VID", category = "Creative"),
        SubjectIconOption(key = "workspaces", label = "Studio", icon = Icons.Rounded.Workspaces, widgetGlyph = "STD", category = "Creative"),
        // Life & Focus
        SubjectIconOption(key = "fitness", label = "Fitness", icon = Icons.Rounded.FitnessCenter, widgetGlyph = "FIT", category = "Life"),
        SubjectIconOption(key = "heart", label = "Wellness", icon = Icons.Rounded.Favorite, widgetGlyph = "♥", category = "Life"),
        SubjectIconOption(key = "star", label = "Favorite", icon = Icons.Rounded.Star, widgetGlyph = "★", category = "Life"),
        SubjectIconOption(key = "trophy", label = "Goals", icon = Icons.Rounded.EmojiEvents, widgetGlyph = "WIN", category = "Life"),
        SubjectIconOption(key = "target", label = "Focus", icon = Icons.Rounded.TrackChanges, widgetGlyph = "AIM", category = "Life"),
        SubjectIconOption(key = "compass", label = "Explore", icon = Icons.Rounded.Explore, widgetGlyph = "NAV", category = "Life"),
        SubjectIconOption(key = "calendar", label = "Schedule", icon = Icons.Rounded.CalendarMonth, widgetGlyph = "CAL", category = "Life"),
        SubjectIconOption(key = "timer", label = "Timer", icon = Icons.Rounded.Timer, widgetGlyph = "TMR", category = "Life")
    )

    val backgroundPaletteHex: List<String> = listOf(
        "#2563EB", // Royal Cobalt
        "#0D9488", // Ocean Teal
        "#7C3AED", // Deep Violet
        "#DB2777", // Berry Rose
        "#D97706", // Warm Amber
        "#059669", // Emerald Sage
        "#DC2626", // Crimson
        "#4F46E5", // Midnight Indigo
        "#0284C7", // Cerulean Sky
        "#B45309", // Terracotta Copper
        "#E11D48", // Coral Red
        "#9333EA", // Amethyst
        "#0891B2", // Lagoon Cyan
        "#65A30D", // Olive Lime
        "#0F766E", // Deep Jade
        "#BE185D", // Magenta Ink
        "#1D4ED8", // Electric Blue
        "#EA580C", // Tangerine
        "#334155", // Architectural Slate
        "#1E293B", // Obsidian Ink
        "#09090B", // Carbon Black
        "#F8FAFC", // Pure Cloud (auto dark ink)
        "#FEF3C7", // Soft Cream
        "#FCE7F3", // Sakura Blush
        "#DCFCE7", // Mint Dew
        "#E0E7FF"  // Mist Indigo
    )

    /** Empty string = Auto contrast (white on dark backgrounds, dark ink on light backgrounds). */
    val iconColorPaletteHex: List<Pair<String, String>> = listOf(
        "" to "Auto",
        "#FFFFFF" to "White",
        "#111318" to "Ink",
        "#FEF08A" to "Soft Gold",
        "#FDE68A" to "Warm Sand",
        "#BAE6FD" to "Ice Blue",
        "#BBF7D0" to "Mint",
        "#FBCFE8" to "Blush",
        "#DDD6FE" to "Lavender",
        "#FCA5A5" to "Soft Coral",
        "#A7F3D0" to "Seafoam"
    )

    fun optionForKey(key: String?): SubjectIconOption {
        val clean = key?.trim()?.lowercase().orEmpty()
        return iconOptions.firstOrNull { it.key == clean } ?: iconOptions.first()
    }

    fun optionsInCategory(category: String): List<SubjectIconOption> {
        if (category.equals("All", ignoreCase = true)) return iconOptions
        return iconOptions.filter { it.category.equals(category, ignoreCase = true) }
    }

    fun parseColorOrDefault(hex: String?, fallback: Color = Color(0xFF2563EB)): Color {
        if (hex.isNullOrBlank()) return fallback
        return runCatching {
            val cleaned = hex.trim().removePrefix("#")
            val parsed = cleaned.toLong(16)
            when (cleaned.length) {
                6 -> Color((0xFF000000L or parsed).toInt())
                8 -> Color(parsed.toInt())
                else -> fallback
            }
        }.getOrDefault(fallback)
    }

    fun resolveIconTint(iconColorHex: String?, backgroundColor: Color): Color {
        if (!iconColorHex.isNullOrBlank()) {
            return parseColorOrDefault(iconColorHex, Color.White)
        }
        return if (backgroundColor.luminance() > 0.56f) Color(0xFF111318) else Color.White
    }

    fun resolveIconArgb(iconColorHex: String?, bgArgb: Int): Int {
        if (!iconColorHex.isNullOrBlank()) {
            val parsed = runCatching { android.graphics.Color.parseColor(iconColorHex.trim()) }.getOrNull()
            if (parsed != null) return parsed
        }
        val r = android.graphics.Color.red(bgArgb) / 255.0
        val g = android.graphics.Color.green(bgArgb) / 255.0
        val b = android.graphics.Color.blue(bgArgb) / 255.0
        val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return if (lum > 0.58) 0xFF111318.toInt() else 0xFFFFFFFF.toInt()
    }
}
