idf_component_register(SRCS "main.c" "audio.c" "console.c" "mesh.c" "radio.c" "relay.c" "saver.c" "ui_assets.c" "ui_fonts.c"
                       INCLUDE_DIRS "." REQUIRES bt nvs_flash esp_timer esp_driver_gpio esp_driver_i2c esp_driver_i2s
                       esp_codec_dev esp_lcd_touch esp_lvgl_port esp_partition mbedtls
                       EMBED_FILES "assets/ciallo.pcm")
