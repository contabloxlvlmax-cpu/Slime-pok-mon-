package com.swordfish.lemuroid.app.shared.game.clone

/**
 * Slime droid: mensagens trocadas entre a tela principal (processo :game)
 * e cada cópia (processos :clone1, :clone2, :clone3).
 */
object CloneProtocol {
    // Host -> cópia
    const val MSG_START = 1
    const val MSG_KEY = 2
    const val MSG_MOTION = 3
    const val MSG_RESIZE = 4
    const val MSG_PAUSE = 5
    const val MSG_RESUME = 6
    const val MSG_FRAME_SPEED = 7
    const val MSG_RESET = 8
    const val MSG_REQUEST_STATE = 9 // cópia salva o estado dela em KEY_STATE_PATH e responde MSG_STATE_SAVED
    const val MSG_LOAD_STATE = 10 // cópia carrega KEY_STATE_PATH (KEY_DESYNC = atrasar aleatoriamente)
    const val MSG_ACK_SHINY = 11 // jogador viu o shiny: parar de piscar
    const val MSG_AUTO_START = 12 // começa o Auto Hunt a partir do estado em KEY_STATE_PATH
    const val MSG_AUTO_STOP = 13
    const val MSG_SET_CHEATS = 14 // KEY_CHEATS = códigos ligados (mesmos da tela principal)

    // Cópia -> host
    const val MSG_SURFACE_PACKAGE = 100
    const val MSG_ERROR = 101
    const val MSG_STATE_SAVED = 102
    const val MSG_SHINY = 103
    const val MSG_AUTO_ATTEMPTS = 104 // arg1 = tentativas feitas nesta tela
    const val MSG_AUTO_UNSUPPORTED = 105
    const val MSG_IGNORED_SHINY = 106 // KEY_SHINY_NAME = shiny que não é o alvo

    const val KEY_HOST_TOKEN = "hostToken"
    const val KEY_DISPLAY_ID = "displayId"
    const val KEY_WIDTH = "width"
    const val KEY_HEIGHT = "height"
    const val KEY_CORE_PATH = "corePath"
    const val KEY_GAME_PATH = "gamePath"
    const val KEY_VIRTUAL_PATHS = "virtualPaths"
    const val KEY_VIRTUAL_FDS = "virtualFds"
    const val KEY_SYSTEM_DIR = "systemDir"
    const val KEY_SAVES_DIR = "savesDir"
    const val KEY_VARIABLE_KEYS = "variableKeys"
    const val KEY_VARIABLE_VALUES = "variableValues"
    const val KEY_STATE_PATH = "statePath"
    const val KEY_SRAM_PATH = "sramPath"
    const val KEY_SKIP_DUPLICATE_FRAMES = "skipDuplicateFrames"
    const val KEY_FRAME_SPEED = "frameSpeed"
    const val KEY_SURFACE_PACKAGE = "surfacePackage"
    const val KEY_PORT = "port"
    const val KEY_SOURCE = "source"
    const val KEY_X = "x"
    const val KEY_Y = "y"
    const val KEY_DESYNC = "desync"
    const val KEY_SHINY_KEY = "shinyKey"
    const val KEY_SHINY_PATH = "shinyPath" // onde a cópia grava o estado NO INSTANTE do shiny
    const val KEY_ERROR = "error"
    const val KEY_CHEATS = "cheats"
    const val KEY_HUNT_MODE = "huntMode"
    const val KEY_TARGET_SPECIES = "targetSpecies" // 0 = qualquer shiny
    const val KEY_SHINY_NAME = "shinyName"
    const val KEY_WATER_DX = "waterDx"
    const val KEY_WATER_DY = "waterDy"
    const val KEY_BOX_DX = "boxDx"
    const val KEY_BOX_DY = "boxDy"
    const val KEY_MASK_PTR = "maskPtr"
    const val KEY_MASK_W = "maskW"
    const val KEY_MASK_H = "maskH"
    const val KEY_MASK = "mask"

    /** Tela principal + 4 cópias. */
    const val MAX_SCREENS = 5
}
