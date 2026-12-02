idf_component_register(SRCS "main.c" "console.c" "radio.c" "relay.c" "ui_assets.c" "ui_fonts.c"
                       INCLUDE_DIRS "." REQUIRES bt nvs_flash esp_timer esp_driver_i2c
                       EMBED_FILES "assets/card_inkee.png" "assets/card_lyd.png")
