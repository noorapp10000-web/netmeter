package com.seif.netmeter

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

object Lang {
    val codes = listOf("en", "ar", "fr", "de", "es", "tr")
    val names = listOf("English", "العربية", "Français", "Deutsch", "Español", "Türkçe")
    var code by mutableStateOf("en")
    fun load(ctx: Context) {
        code = ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).getString("lang", "en") ?: "en"
    }
    fun set(ctx: Context, c: String) {
        code = c
        ctx.getSharedPreferences("nm", Context.MODE_PRIVATE).edit().putString("lang", c).apply()
    }
    fun locale(): Locale = Locale.forLanguageTag(code + "-u-nu-latn")
    val rtl: Boolean get() = code == "ar"
}

fun t(key: String): String {
    val i = Lang.codes.indexOf(Lang.code)
    if (i <= 0) return key
    val s = TR[key]?.getOrNull(i - 1) ?: return key
    return if (key != key.trim()) key.takeWhile { it == ' ' } + s.trim() + key.takeLastWhile { it == ' ' } else s
}

// order: ar, fr, de, es, tr   (English is the key itself)
val TR: Map<String, Array<String>> = mapOf(
    "Overview" to arrayOf("الرئيسية", "Aperçu", "Übersicht", "Resumen", "Genel"),
    "Networks" to arrayOf("الشبكات", "Réseaux", "Netzwerke", "Redes", "Ağlar"),
    "Apps" to arrayOf("التطبيقات", "Applis", "Apps", "Apps", "Uygulamalar"),
    "Settings" to arrayOf("الإعدادات", "Réglages", "Einstellungen", "Ajustes", "Ayarlar"),
    "To count how much data every Wi-Fi network, mobile data and every app uses, Android needs you to grant Usage access once." to arrayOf(
        "عشان نحسب استهلاك كل شبكة واي فاي وباقة الموبايل وكل تطبيق، أندرويد محتاج منك تسمح بالوصول للاستخدام مرة واحدة.",
        "Pour compter la consommation de chaque réseau Wi-Fi, des données mobiles et de chaque appli, Android demande que vous accordiez une fois l'accès à l'utilisation.",
        "Um den Verbrauch jedes WLAN-Netzwerks, der mobilen Daten und jeder App zu zählen, braucht Android einmalig die Berechtigung Nutzungszugriff.",
        "Para contar el consumo de cada red Wi-Fi, de los datos móviles y de cada app, Android necesita que concedas una vez el acceso al uso.",
        "Her Wi-Fi ağının, mobil verinin ve her uygulamanın tüketimini saymak için Android'in bir kez Kullanım erişimi izni vermeni ister."),
    "Grant usage access" to arrayOf("السماح بالوصول للاستخدام", "Accorder l'accès à l'utilisation", "Nutzungszugriff erlauben", "Conceder acceso al uso", "Kullanım erişimine izin ver"),
    "Find NetMeter in the list and turn on Permit usage access. Then come back." to arrayOf(
        "دور على NetMeter في القائمة وفعّل السماح بالوصول للاستخدام، وارجع للتطبيق.",
        "Trouvez NetMeter dans la liste et activez l'autorisation, puis revenez.",
        "Suche NetMeter in der Liste, aktiviere den Zugriff und komm zurück.",
        "Busca NetMeter en la lista, activa el permiso y vuelve.",
        "Listeden NetMeter'i bul, izni aç ve geri dön."),
    "Today" to arrayOf("اليوم", "Aujourd'hui", "Heute", "Hoy", "Bugün"),
    "Yesterday" to arrayOf("امبارح", "Hier", "Gestern", "Ayer", "Dün"),
    "7 days" to arrayOf("٧ أيام", "7 jours", "7 Tage", "7 días", "7 gün"),
    "This month" to arrayOf("الشهر ده", "Ce mois", "Dieser Monat", "Este mes", "Bu ay"),
    "30 days" to arrayOf("٣٠ يوم", "30 jours", "30 Tage", "30 días", "30 gün"),
    "Custom" to arrayOf("مخصص", "Perso", "Eigene", "Otro", "Özel"),
    "Pick dates" to arrayOf("اختار الفترة", "Choisir", "Zeitraum", "Elegir fechas", "Tarih seç"),
    "Apply" to arrayOf("تطبيق", "Appliquer", "Anwenden", "Aplicar", "Uygula"),
    "Cancel" to arrayOf("إلغاء", "Annuler", "Abbrechen", "Cancelar", "İptal"),
    "Total used" to arrayOf("إجمالي الاستخدام", "Total utilisé", "Gesamtverbrauch", "Total usado", "Toplam kullanım"),
    "Wi-Fi  " to arrayOf("واي فاي", "Wi-Fi", "WLAN", "Wi-Fi", "Wi-Fi"),
    "Mobile  " to arrayOf("موبايل", "Mobile", "Mobil", "Móvil", "Mobil"),
    "Daily usage" to arrayOf("الاستخدام اليومي", "Consommation quotidienne", "Täglicher Verbrauch", "Uso diario", "Günlük kullanım"),
    "Tap a bar for details" to arrayOf("اضغط على عمود لعرض التفاصيل", "Touchez une barre pour les détails", "Tippe auf einen Balken für Details", "Toca una barra para ver detalles", "Ayrıntı için bir çubuğa dokun"),
    "   (Wi-Fi " to arrayOf("(واي فاي", "(Wi-Fi", "(WLAN", "(Wi-Fi", "(Wi-Fi"),
    ", Mobile " to arrayOf("، موبايل", ", mobile", ", Mobil", ", móvil", ", mobil"),
    "Down " to arrayOf("تحميل", "Reçu", "Empfangen", "Bajada", "İndirme"),
    "   Up " to arrayOf("رفع", "Envoyé", "Gesendet", "Subida", "Yükleme"),
    "See all" to arrayOf("عرض الكل", "Tout voir", "Alle anzeigen", "Ver todo", "Tümünü gör"),
    "Top apps" to arrayOf("أكتر التطبيقات استهلاكاً", "Applis les plus gourmandes", "Top-Apps", "Apps con más uso", "En çok kullanan uygulamalar"),
    "Show Wi-Fi names" to arrayOf("إظهار أسماء شبكات الواي فاي", "Afficher les noms Wi-Fi", "WLAN-Namen anzeigen", "Mostrar nombres de Wi-Fi", "Wi-Fi adlarını göster"),
    "Keep Wi-Fi names in background" to arrayOf("تسجيل الأسماء في الخلفية", "Enregistrer les noms en arrière-plan", "Namen im Hintergrund erfassen", "Registrar nombres en segundo plano", "Adları arka planda kaydet"),
    "Android only gives an app the Wi-Fi name with Location permission. Your location is never read or stored." to arrayOf(
        "أندرويد مبيدّيش التطبيق اسم الواي فاي غير بإذن الموقع. موقعك عمره ما بيتقرأ ولا بيتخزن.",
        "Android ne donne le nom du Wi-Fi à une appli qu'avec l'autorisation de localisation. Votre position n'est jamais lue ni stockée.",
        "Android gibt den WLAN-Namen nur mit Standortberechtigung an Apps weiter. Dein Standort wird nie gelesen oder gespeichert.",
        "Android solo da el nombre del Wi-Fi a una app con permiso de ubicación. Tu ubicación nunca se lee ni se guarda.",
        "Android, Wi-Fi adını yalnızca konum izniyle uygulamaya verir. Konumun asla okunmaz veya saklanmaz."),
    "Choose Allow all the time, so names are recorded even when the app is closed." to arrayOf(
        "اختار «السماح طوال الوقت» عشان الأسماء تتسجل حتى لو التطبيق مقفول.",
        "Choisissez Toujours autoriser pour que les noms soient enregistrés même quand l'appli est fermée.",
        "Wähle Immer zulassen, damit Namen auch bei geschlossener App erfasst werden.",
        "Elige Permitir siempre para registrar los nombres aunque la app esté cerrada.",
        "Uygulama kapalıyken de adların kaydedilmesi için Her zaman izin ver'i seç."),
    "Data usage" to arrayOf("استهلاك النت", "Consommation de données", "Datenverbrauch", "Uso de datos", "Veri kullanımı"),
    "Every network, every app" to arrayOf("كل شبكة وكل تطبيق", "Chaque réseau, chaque appli", "Jedes Netzwerk, jede App", "Cada red, cada app", "Her ağ, her uygulama"),
    "Tap a network to see its apps" to arrayOf("اضغط على شبكة لعرض تطبيقاتها", "Touchez un réseau pour voir ses applis", "Tippe auf ein Netzwerk, um seine Apps zu sehen", "Toca una red para ver sus apps", "Uygulamalarını görmek için bir ağa dokun"),
    "All networks" to arrayOf("كل الشبكات", "Tous les réseaux", "Alle Netzwerke", "Todas las redes", "Tüm ağlar"),
    "Total " to arrayOf("الإجمالي", "Total", "Gesamt", "Total", "Toplam"),
    "No usage recorded in this period yet. Counting starts from the moment you installed the app." to arrayOf(
        "مفيش استهلاك مسجل في الفترة دي لسه. العداد بيحسب من لحظة تسطيب التطبيق بالظبط.",
        "Aucune consommation enregistrée pour cette période. Le comptage démarre dès l'installation de l'appli.",
        "Für diesen Zeitraum ist noch kein Verbrauch erfasst. Die Zählung beginnt ab der Installation der App.",
        "Aún no hay consumo registrado en este periodo. El conteo empieza desde que instalaste la app.",
        "Bu dönemde henüz kullanım kaydı yok. Sayım uygulamayı kurduğun andan başlar."),
    "Mobile data" to arrayOf("بيانات الموبايل", "Données mobiles", "Mobile Daten", "Datos móviles", "Mobil veri"),
    "Wi-Fi (unknown)" to arrayOf("واي فاي (غير معروف)", "Wi-Fi (inconnu)", "WLAN (unbekannt)", "Wi-Fi (desconocido)", "Wi-Fi (bilinmiyor)"),
    "Removed apps" to arrayOf("تطبيقات محذوفة", "Applis supprimées", "Gelöschte Apps", "Apps eliminadas", "Silinen uygulamalar"),
    "Hotspot and tethering" to arrayOf("الهوتسبوت والمشاركة", "Point d'accès et partage", "Hotspot und Tethering", "Punto de acceso y anclaje", "Hotspot ve bağlantı paylaşımı"),
    "Android OS (root)" to arrayOf("نظام أندرويد (root)", "Système Android (root)", "Android-System (root)", "Sistema Android (root)", "Android sistemi (root)"),
    "Android System" to arrayOf("نظام أندرويد", "Système Android", "Android-System", "Sistema Android", "Android sistemi"),
    "System service" to arrayOf("خدمة نظام", "Service système", "Systemdienst", "Servicio del sistema", "Sistem hizmeti"),
    "B" to arrayOf("بايت", "o", "B", "B", "B"),
    "KB" to arrayOf("كيلوبايت", "Ko", "KB", "KB", "KB"),
    "MB" to arrayOf("ميجابايت", "Mo", "MB", "MB", "MB"),
    "GB" to arrayOf("جيجابايت", "Go", "GB", "GB", "GB"),
    "d" to arrayOf(" يوم", "j", "T", "d", "g"),
    "Appearance" to arrayOf("المظهر", "Apparence", "Darstellung", "Apariencia", "Görünüm"),
    "System" to arrayOf("النظام", "Système", "System", "Sistema", "Sistem"),
    "Light" to arrayOf("فاتح", "Clair", "Hell", "Claro", "Açık"),
    "Dark" to arrayOf("داكن", "Sombre", "Dunkel", "Oscuro", "Koyu"),
    "Language" to arrayOf("اللغة", "Langue", "Sprache", "Idioma", "Dil"),
    "Notifications" to arrayOf("الإشعارات", "Notifications", "Benachrichtigungen", "Notificaciones", "Bildirimler"),
    "Daily total at 12:00 AM" to arrayOf("إشعار الاستهلاك اليومي الساعة ١٢ بالليل", "Total quotidien à minuit", "Tagesverbrauch um Mitternacht", "Total diario a medianoche", "Gece yarısı günlük toplam"),
    "Every day at 12:00 AM you get the day's total across all networks." to arrayOf(
        "كل يوم الساعة ١٢ بالليل هتوصلك رسالة بإجمالي استهلاك اليوم من كل الشبكات.",
        "Chaque jour à minuit, recevez le total du jour pour tous les réseaux.",
        "Jeden Tag um Mitternacht erhältst du den Tagesverbrauch aller Netzwerke.",
        "Cada día a medianoche recibes el total del día de todas las redes.",
        "Her gün gece yarısı tüm ağlardaki günlük toplamı alırsın."),
    "Allow exact alarms" to arrayOf("السماح بالمنبهات الدقيقة", "Autoriser les alarmes exactes", "Exakte Alarme erlauben", "Permitir alarmas exactas", "Tam zamanlı alarmlara izin ver"),
    "Needed so the notification arrives exactly at midnight without an alarm icon." to arrayOf(
        "عشان الإشعار يوصل الساعة ١٢ بالليل بالظبط من غير أيقونة منبه.",
        "Nécessaire pour recevoir la notification à minuit pile, sans icône d'alarme.",
        "Nötig, damit die Benachrichtigung punktgenau um Mitternacht ohne Wecker-Symbol kommt.",
        "Necesario para que la notificación llegue a medianoche en punto sin icono de alarma.",
        "Bildirimin alarm simgesi olmadan gece yarısı tam zamanında gelmesi için gerekir."),
    "Today's data usage" to arrayOf("استهلاك النهارده", "Consommation du jour", "Heutiger Datenverbrauch", "Consumo de hoy", "Bugünkü veri kullanımı"),
    "You used %s today across all networks" to arrayOf("استهلكت النهارده %s من كل الشبكات", "Vous avez utilisé %s aujourd'hui sur tous les réseaux", "Du hast heute %s über alle Netzwerke verbraucht", "Hoy usaste %s en todas las redes", "Bugün tüm ağlarda %s kullandın"),
    "Allow notifications" to arrayOf("السماح بالإشعارات", "Autoriser les notifications", "Benachrichtigungen erlauben", "Permitir notificaciones", "Bildirimlere izin ver"),
    "Designed and developed by Seif Kamel" to arrayOf("تصميم وتطوير سيف كامل", "Conçu et développé par Seif Kamel", "Entworfen und entwickelt von Seif Kamel", "Diseñado y desarrollado por Seif Kamel", "Seif Kamel tarafından tasarlandı ve geliştirildi"),
    "Installed on" to arrayOf("تاريخ ووقت التثبيت", "Installée le", "Installiert am", "Instalada el", "Kurulum zamanı"),
    "Counting since" to arrayOf("العد بدأ من", "Comptage depuis", "Zählung seit", "Contando desde", "Sayım başlangıcı"),
    "Monthly data limit" to arrayOf("حد الاستهلاك الشهري", "Limite mensuelle de données", "Monatliches Datenlimit", "Límite mensual de datos", "Aylık veri sınırı"),
    "Off" to arrayOf("إيقاف", "Désactivé", "Aus", "Desactivado", "Kapalı"),
    "Used %s of %s" to arrayOf("استهلكت %s من %s", "%s utilisés sur %s", "%s von %s verbraucht", "Usado %s de %s", "%s / %s kullanıldı"),
    "%s left" to arrayOf("متبقي %s", "%s restants", "%s übrig", "Quedan %s", "%s kaldı"),
    "Over the limit by %s" to arrayOf("تعديت الحد بـ %s", "Limite dépassée de %s", "Limit um %s überschritten", "Límite superado por %s", "Sınır %s aşıldı"),
    "Get an alert at 90% and 100% of the limit." to arrayOf("هيجيلك تنبيه عند ٩٠٪ و١٠٠٪ من الحد.", "Alerte à 90 % et 100 % de la limite.", "Warnung bei 90 % und 100 % des Limits.", "Aviso al 90 % y al 100 % del límite.", "Sınırın %90 ve %100'ünde uyarı alırsın."),
    "Data limit reached" to arrayOf("وصلت لحد الاستهلاك", "Limite de données atteinte", "Datenlimit erreicht", "Límite de datos alcanzado", "Veri sınırına ulaşıldı"),
    "Data limit almost reached" to arrayOf("قربت توصل لحد الاستهلاك", "Limite de données bientôt atteinte", "Datenlimit fast erreicht", "Casi alcanzas el límite de datos", "Veri sınırına yaklaştın"),
    "You have used %s of your %s monthly limit." to arrayOf("استهلكت %s من حدك الشهري %s.", "Vous avez utilisé %s de votre limite mensuelle de %s.", "Du hast %s deines Monatslimits von %s verbraucht.", "Has usado %s de tu límite mensual de %s.", "Aylık %2\$s sınırının %1\$s kadarını kullandın."),
    "Daily average" to arrayOf("المتوسط اليومي", "Moyenne par jour", "Tagesdurchschnitt", "Promedio diario", "Günlük ortalama"),
    "Peak day" to arrayOf("أعلى يوم", "Jour le plus chargé", "Spitzentag", "Día de mayor uso", "En yoğun gün"),
    "Search apps" to arrayOf("ابحث عن تطبيق", "Rechercher une appli", "App suchen", "Buscar app", "Uygulama ara"),
    "Start date" to arrayOf("من", "Début", "Start", "Inicio", "Başlangıç"),
    "End date" to arrayOf("إلى", "Fin", "Ende", "Fin", "Bitiş"),
    "Select a start day, then an end day" to arrayOf("اختار يوم البداية وبعدين يوم النهاية", "Choisissez le jour de début, puis de fin", "Wähle Starttag, dann Endtag", "Elige el día de inicio y luego el final", "Önce başlangıç, sonra bitiş gününü seç"),
    "Select dates" to arrayOf("اختار الفترة", "Choisir les dates", "Zeitraum wählen", "Elegir fechas", "Tarihleri seç"),
    "No apps found" to arrayOf("مفيش تطبيقات", "Aucune appli trouvée", "Keine Apps gefunden", "No se encontraron apps", "Uygulama bulunamadı"),
    "Insights" to arrayOf("ملخص", "Aperçu rapide", "Einblicke", "Resumen rápido", "Özet"),
    "Tracking" to arrayOf("التتبع", "Suivi", "Erfassung", "Seguimiento", "Takip"),
    "You have used %s of your %s daily limit." to arrayOf("استهلكت %s من حدك اليومي %s.", "Vous avez utilisé %s de votre limite quotidienne de %s.", "Du hast %s deines Tageslimits von %s verbraucht.", "Has usado %s de tu límite diario de %s.", "Günlük %2\$s sınırının %1\$s kadarını kullandın."),
    "Daily data limit" to arrayOf("حد الاستهلاك اليومي", "Limite quotidienne de données", "Tägliches Datenlimit", "Límite diario de datos", "Günlük veri sınırı"),
)
