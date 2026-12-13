# Slime droid

Emulador de Game Boy, Game Boy Color e GBA para Android, feito pra caçar shiny.
Criado por **Alexandre Gabriel**.

- **Site:** https://contabloxlvlmax-cpu.github.io/Slime-pok-mon-/
- **Baixar o APK:** [docs/Slime-droid.apk](docs/Slime-droid.apk)
- **Relatar bug:** aba [Issues](../../issues) (o botão BUG do app abre uma já preenchida)
- **Grupo no WhatsApp:** https://chat.whatsapp.com/JUOqemLLGQn4ylQvd0G46z
- **Apoie com Pix:** (81) 99614-3997

## Pastas

| Pasta | O que tem |
|---|---|
| `docs/` | O site (GitHub Pages) e o APK |
| `lemuroid-app/` | O app Android |
| `engine/` | Mudanças no núcleo mGBA (`mgba-slime.patch`) |

## Compilar

```
./gradlew :lemuroid-app:assembleFreeDynamicRelease
```

## Licenças

O Slime droid é baseado no [Lemuroid](https://github.com/Swordfish90/Lemuroid) (GPL-3.0),
usa o [mGBA](https://mgba.io) (MPL-2.0) e o LibretroDroid (GPL-3.0). Este código segue a GPL-3.0 (veja `COPYING`).
Nenhuma ROM é distribuída aqui.
