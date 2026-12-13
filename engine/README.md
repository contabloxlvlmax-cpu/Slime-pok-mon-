# Motor Slime (mGBA)

`libmgba_libretro_android.so` em `lemuroid-app/src/main/jniLibs` é o mGBA do libretro
(github.com/libretro/mgba) com `mgba-slime.patch` aplicado: `slime_read`, `slime_write`
(memória e remendos na ROM) e `slime_call` (chamar funções do jogo).

Compilar: CMake + NDK r26d, `-DBUILD_LIBRETRO=ON`, alvo `mgba_libretro`, depois `llvm-strip`.
A ponte Java/JNI está no módulo `libretrodroid` (LibretroDroid 0.14.0 + funções slime*).
