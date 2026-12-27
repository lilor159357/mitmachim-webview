# מתמחים טופ — אפליקציית WebView לאנדרואיד

אפליקציית אנדרואיד קלה ומהירה עבור האתר [https://mitmachim.top/](https://mitmachim.top/).

## מאפיינים עיקריים
- טעינה ישירה של `https://mitmachim.top/` עם שמירת התחברות (Cookies + DOM Storage).
- חסימה קפדנית של קישורים שאינם שייכים ל-`mitmachim.top` (או תתי-דומיינים שלו):
  - אם מותקן דפדפן חיצוני במכשיר — הקישור נפתח בדפדפן החיצוני.
  - אם אין דפדפן מותקן — הקישור נחסם ומוצגת הודעה ברורה בעברית.
  - מניעת עקיפות נפוצות (`evil-mitmachim.top`, `mitmachim.top.evil.com`, `mitmachim.top@evil.com`, `javascript:`, `file:`, `intent:` וכו').
- הבנייה מתבצעת אוטומטית בענן באמצעות GitHub Actions (כולל בדיקות יחידה ל-`UrlPolicy`).
