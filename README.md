# Kadr Asystent (Android)

Aparat z asystentem kadru (jak w aplikacji Framed): skan sceny (przycisk iskry), własny kadr rysowany palcem
ze śledzeniem obiektu, podpowiedzi przesunięcia i zoomu, proporcje 3:4 / 4:5 / 1:1 / 9:16, poziomica,
przyciski zoomu .5x/1x/2x/5x, flash, HDR (programowy), samowyzwalacz, korekta ekspozycji (EV),
tryb wideo, style kolorów na żywo i edytor kolorów zrobionego zdjęcia.

## Budowanie bez Android Studio
Wgraj projekt do repozytorium na GitHubie (z `.github`), w zakładce Actions poczekaj na "Build APK"
i pobierz plik z sekcji Artifacts.

## Pliki
- MainActivity.kt – aparat (CameraX), UI, zdjęcia, wideo, asystent kadru
- Framing.kt – logika oceny kadru i podpowiedzi
- FramingAnalyzer.kt – wykrywanie obiektów/twarzy (ML Kit), tylko gdy asystent jest włączony
- OverlayView.kt – siatka, maska proporcji, kadr, poziomica
- EditActivity.kt – edytor kolorów (zapisuje kopię)
- ColorStyle.kt, Hdr.kt, MediaSaver.kt
