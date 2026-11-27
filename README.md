# Kadr Asystent (Android)

Aparat z podpowiedziami kadru (przesuń, przybliż, oddal), siatką trójpodziału
i stylami kolorów. Funkcje: przełączanie kamer, okrągły spust, tryby ZDJĘCIE/WIDEO
(przesunięcie palcem w lewo/prawo), flash, HDR (programowy), ustawienia
i edytor kolorów zrobionego zdjęcia (miniatura w lewym dolnym rogu).

## Budowanie bez Android Studio
Wgraj projekt do repozytorium na GitHubie (razem z `.github`), w zakładce Actions
poczekaj na "Build APK" i pobierz plik z sekcji Artifacts.

## Pliki
- MainActivity.kt – aparat (CameraX), zdjęcia, wideo, ustawienia, gesty
- EditActivity.kt – edytor kolorów zdjęcia (zapisuje kopię)
- FramingAnalyzer.kt – wykrywanie obiektu/twarzy (ML Kit) i podpowiedzi
- OverlayView.kt – siatka, ramka obiektu, punkt docelowy
- ColorStyle.kt – style kolorów
- Hdr.kt – programowy efekt HDR
- MediaSaver.kt – zapis zdjęć do galerii
