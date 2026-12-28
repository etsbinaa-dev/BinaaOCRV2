package com.binaa.ocr.guard

/**
 * لقطة شاشة ليست إيصالًا: لوحة الإشعارات (تُرسل كدليل) أو شاشات Binaa OCR نفسها.
 * فيها أسماء البنوك وأرقام (مثل «48,31 Mo» للتنزيل)، فيظنها القارئ إيصالًا. علاماتها ثابتة فتُتجاهل.
 */
object NotAReceipt {

    private val MARKERS = listOf(
        // لوحة الإشعارات (فرنسية/عربية/إنجليزية)
        "paramètres notif", "parametres notif", "effacer", "appuyez ici pour voir", "téléchargement terminé",
        "notification settings", "clear all", "إعدادات الإشعارات", "مسح الكل",
        // شاشات Binaa OCR
        "دفتر البنوك", "أدخلته", "قيّدتها", "قيدتها", "شراء مباشر", "الحارس يعمل", "إيصال جديد — لم يُدخل",
    )

    /** نص اللقطة (كل أسطرها) يدل على أنها ليست إيصالًا. */
    fun matches(lines: List<String>): Boolean {
        val text = lines.joinToString("\n").lowercase()
        return MARKERS.any { it in text }
    }
}
