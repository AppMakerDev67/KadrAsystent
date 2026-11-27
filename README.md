# Kadr Asystent (Android)

Aparat, który na żywo podpowiada kadr: gdzie przesunąć aparat, kiedy przybliżyć/oddalić,
pokazuje siatkę trójpodziału i pozwala wybrać styl kolorów ("Rozświetl", Żywy, Ciepły, Chłodny, Filmowy).

## Uruchomienie
1. Zainstaluj Android Studio (Koala 2024.1 lub nowsze).
2. File -> Open -> wskaż folder `KadrAsystent`, poczekaj na Gradle Sync.
3. Podłącz telefon (Opcje programisty + Debugowanie USB) i kliknij Run.
   Do testów wskazówek lepszy jest prawdziwy telefon niż emulator.

## Pliki
- `MainActivity.kt` – CameraX, przyciski, zoom, zapis zdjęć
- `FramingAnalyzer.kt` – wykrywanie obiektu/twarzy (ML Kit) i logika podpowiedzi
- `OverlayView.kt` – siatka, ramka obiektu, punkt docelowy
- `ColorStyle.kt` – style kolorów

## Wymagania
minSdk 29 (Android 10+), zapis do Pictures/KadrAsystent.

## Budowanie bez Android Studio (GitHub Actions)
Wgraj projekt (razem z folderem `.github`) do repozytorium na GitHubie, wejdź w zakładkę Actions,
poczekaj na zakończenie "Build APK" i pobierz plik z sekcji Artifacts.
