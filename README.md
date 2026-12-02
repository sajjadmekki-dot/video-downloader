# منزّل الفيديوهات 📥

تطبيق أندرويد لتنزيل الفيديوهات بأعلى دقة (لحد 4K) من يوتيوب، تيك توك، انستغرام، فيسبوك، X، وأكثر من 1000 موقع.
مبني على [yt-dlp](https://github.com/yt-dlp/yt-dlp) عن طريق مكتبة [youtubedl-android](https://github.com/yausername/youtubedl-android).

## التنصيب
روح لصفحة **Releases** ونزّل آخر ملف `VideoDownloader.apk` ونصبه (فعّل "السماح بالتثبيت من مصادر غير معروفة").

## الاستخدام
- الصق الرابط واختار الدقة واضغط تنزيل، أو
- من يوتيوب/تيك توك اضغط **مشاركة ← منزّل الفيديوهات** ويبدي التنزيل مباشرة.

الفيديوهات تنحفظ بـ `Movies/VideoDownloader` والصوت بـ `Music/VideoDownloader`.

## البناء
كل push على `main` يبني الـ APK تلقائياً عن طريق GitHub Actions وينشره بـ Releases.
