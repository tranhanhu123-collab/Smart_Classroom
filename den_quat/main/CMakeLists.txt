idf_component_register(
    SRCS "den_quat.c"
    INCLUDE_DIRS "."
    REQUIRES 
        esp_driver_ledc
        esp_driver_uart
        esp_driver_gpio
        esp_driver_i2c
        esp_wifi
        esp_event
        esp_netif
        nvs_flash
        esp_http_client
        esp_http_server
        mbedtls
        json
        dht 
        bh1750 
        i2cdev
)