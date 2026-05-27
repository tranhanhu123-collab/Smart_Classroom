#include <stdio.h>
#include <string.h>
#include <ctype.h>
#include <stdbool.h>

#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/event_groups.h"
#include "freertos/semphr.h"

#include "driver/ledc.h"
#include "esp_err.h"
#include "esp_log.h"
#include "esp_crt_bundle.h"
#include "nvs_flash.h"
#include "esp_wifi.h"
#include "esp_event.h"
#include "esp_netif.h"
#include "esp_http_client.h"

#include "cJSON.h"
#include "dht.h"
#include "bh1750.h"
#include "i2cdev.h"

static const char *TAG = "AIOT_FIREBASE";

/* =====================================================
   WIFI + FIREBASE
   ===================================================== */
#define WIFI_SSID   "Tram ca phe"
#define WIFI_PASS   "uonglame"

#define FB_HOST     "https://aiotclassroom-default-rtdb.asia-southeast1.firebasedatabase.app"
#define FB_AUTH     ""

#define FB_ROOT_PATH            "/smart_classroom.json"
#define FB_SENSOR_ROOT_PATH     "/smart_classroom/sensor.json"
#define FB_OUTPUT_ROOT_PATH     "/smart_classroom/output.json"

/* =====================================================
   GPIO + PWM
   ===================================================== */
#define FAN_IN1_PIN         16
#define FAN_IN2_PIN         18
#define LED_PIN             17

#define LEDC_MODE           LEDC_LOW_SPEED_MODE
#define LEDC_TIMER_FAN      LEDC_TIMER_0
#define LEDC_TIMER_LED      LEDC_TIMER_1
#define LEDC_FREQ_FAN       500
#define LEDC_FREQ_LED       5000
#define LEDC_RES            LEDC_TIMER_8_BIT

#define FAN_IN1_CHANNEL     LEDC_CHANNEL_0
#define FAN_IN2_CHANNEL     LEDC_CHANNEL_1
#define LED_CHANNEL         LEDC_CHANNEL_2

#define LED_ACTIVE_LOW      0

#define FAN_MIN_RUN_PWM     80
#define FAN_DIRECT_START    150
#define FAN_KICK_PWM        150
#define FAN_KICK_TIME_MS    400

/* =====================================================
   SENSOR
   ===================================================== */
#define DHT11_GPIO          GPIO_NUM_4

#define I2C_MASTER_SCL_IO   GPIO_NUM_9
#define I2C_MASTER_SDA_IO   GPIO_NUM_8
#define I2C_MASTER_PORT     I2C_NUM_0

#define DHT_READ_RETRIES    3
#define DHT_RETRY_DELAY_MS  60

/* =====================================================
   TASK PERIODS
   ===================================================== */
#define SENSOR_PERIOD_MS        2000
#define CONTROL_PERIOD_MS       250
#define APPLY_PERIOD_MS         30
#define OUTPUT_PUSH_PERIOD_MS   150
#define SENSOR_PUSH_PERIOD_MS   2000

static i2c_dev_t g_bh1750_dev;

/* =====================================================
   DATA STRUCTS
   ===================================================== */
typedef struct {
    float temperature;
    float humidity;
    float lux;
    float people;
} SensorData;

typedef struct {
    char mode[16];
    int fan_manual;
    int light_manual;
} ControlData;

typedef struct {
    int fan_target;
    int light_target;
    int led_current;
    int last_fan_applied;
    int fan_is_running;
} OutputData;

static SensorData g_sensor = {
    .temperature = 28.0f,
    .humidity = 65.0f,
    .lux = 300.0f,
    .people = 0.0f
};

static ControlData g_control = {
    .mode = "auto",
    .fan_manual = 0,
    .light_manual = 0
};

static OutputData g_output = {
    .fan_target = 0,
    .light_target = 0,
    .led_current = 0,
    .last_fan_applied = -1,
    .fan_is_running = 0
};

static SemaphoreHandle_t g_lock;

/* =====================================================
   WIFI EVENT
   ===================================================== */
static EventGroupHandle_t wifi_event_group;
#define WIFI_CONNECTED_BIT BIT0
#define WIFI_FAIL_BIT      BIT1
static int s_retry_num = 0;

/* =====================================================
   UTIL
   ===================================================== */
static int clamp_int(int x, int minv, int maxv)
{
    if (x < minv) return minv;
    if (x > maxv) return maxv;
    return x;
}

static float clamp_float(float x, float minv, float maxv)
{
    if (x < minv) return minv;
    if (x > maxv) return maxv;
    return x;
}

static void trim_spaces(char *s)
{
    int start = 0;
    while (s[start] == ' ' || s[start] == '\t') start++;

    int len = (int)strlen(s);
    while (len > start && (s[len - 1] == ' ' || s[len - 1] == '\t')) {
        s[len - 1] = '\0';
        len--;
    }

    if (start > 0) {
        memmove(s, s + start, strlen(s + start) + 1);
    }
}

static void to_lower_str(char *s)
{
    for (int i = 0; s[i]; i++) {
        s[i] = (char)tolower((unsigned char)s[i]);
    }
}

static void normalize_mode(char *mode, size_t size)
{
    if (!mode || size == 0) return;

    mode[size - 1] = '\0';
    trim_spaces(mode);
    to_lower_str(mode);

    if (strcmp(mode, "manual") != 0 && strcmp(mode, "auto") != 0) {
        strncpy(mode, "auto", size - 1);
        mode[size - 1] = '\0';
    }
}

static int apply_active_low_if_needed(int pwm, int active_low)
{
    pwm = clamp_int(pwm, 0, 255);
    if (active_low) return 255 - pwm;
    return pwm;
}

static int ramp_toward_target(int current, int target, int step)
{
    if (current < target) {
        current += step;
        if (current > target) current = target;
    } else if (current > target) {
        current -= step;
        if (current < target) current = target;
    }
    return current;
}

/* =====================================================
   FUZZY HELPERS
   ===================================================== */
static float trapmf(float x, float a, float b, float c, float d)
{
    if (x <= a || x >= d) return 0.0f;
    if (x >= b && x <= c) return 1.0f;
    if (x > a && x < b) return (x - a) / (b - a);
    return (d - x) / (d - c);
}

static float trimf(float x, float a, float b, float c)
{
    if (x <= a || x >= c) return 0.0f;
    if (x == b) return 1.0f;
    if (x > a && x < b) return (x - a) / (b - a);
    return (c - x) / (c - b);
}

/* =====================================================
   FUZZY FAN
   ===================================================== */
static float mu_temp_cool(float t)   { return trapmf(t, 18, 18, 22, 26); }
static float mu_temp_normal(float t) { return trimf(t, 24, 28, 32); }
static float mu_temp_hot(float t)    { return trapmf(t, 30, 34, 40, 40); }

static float mu_people_few(float p)     { return trapmf(p, 0, 0, 2, 5); }
static float mu_people_medium(float p)  { return trimf(p, 3, 7, 11); }
static float mu_people_crowded(float p) { return trapmf(p, 8, 12, 20, 20); }

static float mu_out_zero(float y)   { return trapmf(y, 0, 0, 10, 25); }
static float mu_out_low(float y)    { return trimf(y, 15, 30, 45); }
static float mu_out_medium(float y) { return trimf(y, 40, 55, 70); }
static float mu_out_high(float y)   { return trapmf(y, 65, 80, 100, 100); }

static float fuzzy_fan_percent(float temp, float people, float humidity)
{
    if (people <= 0.1f) return 0.0f;

    float cool   = mu_temp_cool(temp);
    float normal = mu_temp_normal(temp);
    float hot    = mu_temp_hot(temp);

    float few     = mu_people_few(people);
    float medium  = mu_people_medium(people);
    float crowded = mu_people_crowded(people);

    float r1 = (cool   < few)     ? cool   : few;
    float r2 = (cool   < medium)  ? cool   : medium;
    float r3 = (cool   < crowded) ? cool   : crowded;

    float r4 = (normal < few)     ? normal : few;
    float r5 = (normal < medium)  ? normal : medium;
    float r6 = (normal < crowded) ? normal : crowded;

    float r7 = (hot    < few)     ? hot    : few;
    float r8 = (hot    < medium)  ? hot    : medium;
    float r9 = (hot    < crowded) ? hot    : crowded;

    float numerator = 0.0f;
    float denominator = 0.0f;

    for (int y = 0; y <= 100; y++) {
        float fy_zero   = mu_out_zero((float)y);
        float fy_low    = mu_out_low((float)y);
        float fy_medium = mu_out_medium((float)y);
        float fy_high   = mu_out_high((float)y);

        float a_zero   = (r1 < fy_zero)   ? r1 : fy_zero;
        float a_low_1  = (r2 < fy_low)    ? r2 : fy_low;
        float a_low_2  = (r4 < fy_low)    ? r4 : fy_low;
        float a_med_1  = (r3 < fy_medium) ? r3 : fy_medium;
        float a_med_2  = (r5 < fy_medium) ? r5 : fy_medium;
        float a_med_3  = (r7 < fy_medium) ? r7 : fy_medium;
        float a_hi_1   = (r6 < fy_high)   ? r6 : fy_high;
        float a_hi_2   = (r8 < fy_high)   ? r8 : fy_high;
        float a_hi_3   = (r9 < fy_high)   ? r9 : fy_high;

        float agg = a_zero;
        if (a_low_1 > agg) agg = a_low_1;
        if (a_low_2 > agg) agg = a_low_2;
        if (a_med_1 > agg) agg = a_med_1;
        if (a_med_2 > agg) agg = a_med_2;
        if (a_med_3 > agg) agg = a_med_3;
        if (a_hi_1 > agg)  agg = a_hi_1;
        if (a_hi_2 > agg)  agg = a_hi_2;
        if (a_hi_3 > agg)  agg = a_hi_3;

        numerator += (float)y * agg;
        denominator += agg;
    }

    float result = 0.0f;
    if (denominator > 0.0001f) {
        result = numerator / denominator;
    }

    if (humidity >= 80.0f) {
        result += 10.0f;
    } else if (humidity >= 70.0f) {
        result += 5.0f;
    }

    return clamp_float(result, 0.0f, 100.0f);
}

/* =====================================================
   FUZZY LED
   ===================================================== */
static float mu_light_dark(float l)    { return trapmf(l, 0, 0, 100, 250); }
static float mu_light_normal(float l)  { return trimf(l, 200, 400, 600); }
static float mu_light_bright(float l)  { return trapmf(l, 500, 700, 1200, 1200); }

static float mu_led_off(float y)     { return trapmf(y, 0, 0, 5, 15); }
static float mu_led_low(float y)     { return trimf(y, 10, 30, 50); }
static float mu_led_medium(float y)  { return trimf(y, 40, 60, 80); }
static float mu_led_high(float y)    { return trapmf(y, 70, 85, 100, 100); }

static float fuzzy_led_percent(float light, float people)
{
    if (people <= 0.1f) return 0.0f;

    float dark   = mu_light_dark(light);
    float normal = mu_light_normal(light);
    float bright = mu_light_bright(light);

    float few     = mu_people_few(people);
    float medium  = mu_people_medium(people);
    float crowded = mu_people_crowded(people);

    float r1 = (dark   < few)     ? dark   : few;
    float r2 = (dark   < medium)  ? dark   : medium;
    float r3 = (dark   < crowded) ? dark   : crowded;

    float r4 = (normal < few)     ? normal : few;
    float r5 = (normal < medium)  ? normal : medium;
    float r6 = (normal < crowded) ? normal : crowded;

    float r7 = (bright < few)     ? bright : few;
    float r8 = (bright < medium)  ? bright : medium;
    float r9 = (bright < crowded) ? bright : crowded;

    float numerator = 0.0f;
    float denominator = 0.0f;

    for (int y = 0; y <= 100; y++) {
        float fy_off    = mu_led_off((float)y);
        float fy_low    = mu_led_low((float)y);
        float fy_medium = mu_led_medium((float)y);
        float fy_high   = mu_led_high((float)y);

        float a_med_1 = (r1 < fy_medium) ? r1 : fy_medium;
        float a_hi_1  = (r2 < fy_high)   ? r2 : fy_high;
        float a_hi_2  = (r3 < fy_high)   ? r3 : fy_high;

        float a_low_1 = (r4 < fy_low)    ? r4 : fy_low;
        float a_med_2 = (r5 < fy_medium) ? r5 : fy_medium;
        float a_med_3 = (r6 < fy_medium) ? r6 : fy_medium;

        float a_off   = (r7 < fy_off)    ? r7 : fy_off;
        float a_low_2 = (r8 < fy_low)    ? r8 : fy_low;
        float a_low_3 = (r9 < fy_low)    ? r9 : fy_low;

        float agg = a_off;
        if (a_low_1 > agg) agg = a_low_1;
        if (a_low_2 > agg) agg = a_low_2;
        if (a_low_3 > agg) agg = a_low_3;
        if (a_med_1 > agg) agg = a_med_1;
        if (a_med_2 > agg) agg = a_med_2;
        if (a_med_3 > agg) agg = a_med_3;
        if (a_hi_1 > agg)  agg = a_hi_1;
        if (a_hi_2 > agg)  agg = a_hi_2;

        numerator += (float)y * agg;
        denominator += agg;
    }

    if (denominator < 0.0001f) return 0.0f;
    return clamp_float(numerator / denominator, 0.0f, 100.0f);
}

/* =====================================================
   PWM MAP
   ===================================================== */
static int percent_to_pwm_for_fan(float percent)
{
    percent = clamp_float(percent, 0.0f, 100.0f);
    if (percent <= 0.0f) return 0;

    int pwm = FAN_MIN_RUN_PWM + (int)((percent / 100.0f) * (255 - FAN_MIN_RUN_PWM) + 0.5f);
    return clamp_int(pwm, FAN_MIN_RUN_PWM, 255);
}

static int percent_to_pwm_for_led(float percent)
{
    int pwm = (int)(percent * 255.0f / 100.0f + 0.5f);
    return clamp_int(pwm, 0, 255);
}

/* =====================================================
   PWM INIT + APPLY
   ===================================================== */
static void ledc_timer_init_simple(ledc_timer_t timer, uint32_t freq_hz)
{
    ledc_timer_config_t cfg = {
        .speed_mode = LEDC_MODE,
        .timer_num = timer,
        .duty_resolution = LEDC_RES,
        .freq_hz = freq_hz,
        .clk_cfg = LEDC_AUTO_CLK
    };
    ESP_ERROR_CHECK(ledc_timer_config(&cfg));
}

static void ledc_channel_init_simple(int gpio, ledc_channel_t ch, ledc_timer_t timer, int duty)
{
    ledc_channel_config_t cfg = {
        .gpio_num = gpio,
        .speed_mode = LEDC_MODE,
        .channel = ch,
        .timer_sel = timer,
        .duty = duty,
        .hpoint = 0
    };
    ESP_ERROR_CHECK(ledc_channel_config(&cfg));
}

static void pwm_init(void)
{
    ledc_timer_init_simple(LEDC_TIMER_FAN, LEDC_FREQ_FAN);
    ledc_timer_init_simple(LEDC_TIMER_LED, LEDC_FREQ_LED);

    ledc_channel_init_simple(FAN_IN1_PIN, FAN_IN1_CHANNEL, LEDC_TIMER_FAN, 0);
    ledc_channel_init_simple(FAN_IN2_PIN, FAN_IN2_CHANNEL, LEDC_TIMER_FAN, 0);
    ledc_channel_init_simple(LED_PIN, LED_CHANNEL, LEDC_TIMER_LED,
                             apply_active_low_if_needed(0, LED_ACTIVE_LOW));
}

static void fan_forward_raw(int pwm)
{
    pwm = clamp_int(pwm, 0, 255);

    ledc_set_duty(LEDC_MODE, FAN_IN1_CHANNEL, pwm);
    ledc_update_duty(LEDC_MODE, FAN_IN1_CHANNEL);

    ledc_set_duty(LEDC_MODE, FAN_IN2_CHANNEL, 0);
    ledc_update_duty(LEDC_MODE, FAN_IN2_CHANNEL);
}

static void fan_apply_target(int pwm)
{
    pwm = clamp_int(pwm, 0, 255);

    xSemaphoreTake(g_lock, portMAX_DELAY);

    if (pwm < FAN_MIN_RUN_PWM) {
        fan_forward_raw(0);
        g_output.fan_is_running = 0;
        g_output.last_fan_applied = 0;
        xSemaphoreGive(g_lock);
        return;
    }

    if (!g_output.fan_is_running && pwm < FAN_DIRECT_START) {
        xSemaphoreGive(g_lock);

        fan_forward_raw(FAN_KICK_PWM);
        vTaskDelay(pdMS_TO_TICKS(FAN_KICK_TIME_MS));
        fan_forward_raw(pwm);

        xSemaphoreTake(g_lock, portMAX_DELAY);
        g_output.fan_is_running = 1;
        g_output.last_fan_applied = pwm;
        xSemaphoreGive(g_lock);
        return;
    }

    fan_forward_raw(pwm);
    g_output.fan_is_running = 1;
    g_output.last_fan_applied = pwm;
    xSemaphoreGive(g_lock);
}

static void led_apply_immediate(int pwm)
{
    pwm = clamp_int(pwm, 0, 255);
    int real_led_pwm = apply_active_low_if_needed(pwm, LED_ACTIVE_LOW);

    ledc_set_duty(LEDC_MODE, LED_CHANNEL, real_led_pwm);
    ledc_update_duty(LEDC_MODE, LED_CHANNEL);
}

/* =====================================================
   SENSOR LIB HELPERS
   ===================================================== */
static esp_err_t dht11_read_retry(float *temperature, float *humidity)
{
    esp_err_t err = ESP_FAIL;

    for (int i = 0; i < DHT_READ_RETRIES; i++) {
        err = dht_read_float_data(DHT_TYPE_DHT11, DHT11_GPIO, humidity, temperature);
        if (err == ESP_OK) return ESP_OK;
        vTaskDelay(pdMS_TO_TICKS(DHT_RETRY_DELAY_MS));
    }

    return err;
}

static esp_err_t bh1750_sensor_init(void)
{
    memset(&g_bh1750_dev, 0, sizeof(g_bh1750_dev));

    ESP_ERROR_CHECK(i2cdev_init());
    ESP_ERROR_CHECK(bh1750_init_desc(&g_bh1750_dev, BH1750_ADDR_LO, I2C_MASTER_PORT,
                                     I2C_MASTER_SDA_IO, I2C_MASTER_SCL_IO));
    ESP_ERROR_CHECK(bh1750_setup(&g_bh1750_dev, BH1750_MODE_CONTINUOUS, BH1750_RES_HIGH));

    vTaskDelay(pdMS_TO_TICKS(180));
    return ESP_OK;
}

static esp_err_t bh1750_read_lux(float *lux)
{
    uint16_t level = 0;
    esp_err_t err = bh1750_read(&g_bh1750_dev, &level);
    if (err != ESP_OK) return err;

    *lux = (float)level;
    return ESP_OK;
}

/* =====================================================
   WIFI
   ===================================================== */
static void wifi_event_handler(void *arg, esp_event_base_t event_base,
                               int32_t event_id, void *event_data)
{
    if (event_base == WIFI_EVENT && event_id == WIFI_EVENT_STA_START) {
        esp_wifi_connect();
    }
    else if (event_base == WIFI_EVENT && event_id == WIFI_EVENT_STA_DISCONNECTED) {
        if (s_retry_num < 10) {
            esp_wifi_connect();
            s_retry_num++;
            ESP_LOGW(TAG, "Thu ket noi lai Wi-Fi... (%d)", s_retry_num);
        } else {
            xEventGroupSetBits(wifi_event_group, WIFI_FAIL_BIT);
        }
    }
    else if (event_base == IP_EVENT && event_id == IP_EVENT_STA_GOT_IP) {
        ip_event_got_ip_t *event = (ip_event_got_ip_t *)event_data;
        ESP_LOGI(TAG, "Da co IP: " IPSTR, IP2STR(&event->ip_info.ip));
        s_retry_num = 0;
        xEventGroupSetBits(wifi_event_group, WIFI_CONNECTED_BIT);
    }
}

static void wifi_init_sta(void)
{
    wifi_event_group = xEventGroupCreate();

    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    esp_netif_create_default_wifi_sta();

    wifi_init_config_t cfg = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&cfg));

    esp_event_handler_instance_t instance_any_id;
    esp_event_handler_instance_t instance_got_ip;

    ESP_ERROR_CHECK(esp_event_handler_instance_register(
        WIFI_EVENT, ESP_EVENT_ANY_ID, &wifi_event_handler, NULL, &instance_any_id));

    ESP_ERROR_CHECK(esp_event_handler_instance_register(
        IP_EVENT, IP_EVENT_STA_GOT_IP, &wifi_event_handler, NULL, &instance_got_ip));

    wifi_config_t wifi_config = {0};

    strncpy((char *)wifi_config.sta.ssid, WIFI_SSID, sizeof(wifi_config.sta.ssid));
    strncpy((char *)wifi_config.sta.password, WIFI_PASS, sizeof(wifi_config.sta.password));

    wifi_config.sta.threshold.authmode = WIFI_AUTH_WPA2_PSK;
    wifi_config.sta.pmf_cfg.capable = true;
    wifi_config.sta.pmf_cfg.required = false;

    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_STA));
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_STA, &wifi_config));
    ESP_ERROR_CHECK(esp_wifi_start());

    EventBits_t bits = xEventGroupWaitBits(
        wifi_event_group,
        WIFI_CONNECTED_BIT | WIFI_FAIL_BIT,
        pdFALSE,
        pdFALSE,
        pdMS_TO_TICKS(15000)
    );

    if (!(bits & WIFI_CONNECTED_BIT)) {
        ESP_LOGE(TAG, "Khong ket noi duoc Wi-Fi");
    }
}

/* =====================================================
   FIREBASE HTTP
   ===================================================== */
static esp_err_t firebase_request(esp_http_client_method_t method,
                                  const char *path,
                                  const char *payload,
                                  char *out,
                                  size_t out_size,
                                  int *status_code)
{
    char url[320];
    snprintf(url, sizeof(url), "%s%s%s", FB_HOST, path, FB_AUTH);

    esp_http_client_config_t config = {
        .url = url,
        .method = method,
        .timeout_ms = 5000,
        .transport_type = HTTP_TRANSPORT_OVER_SSL,
        .crt_bundle_attach = esp_crt_bundle_attach
    };

    esp_http_client_handle_t client = esp_http_client_init(&config);
    if (!client) {
        ESP_LOGE(TAG, "Khong tao duoc HTTP client cho %s", path);
        return ESP_FAIL;
    }

    if (payload) {
        esp_http_client_set_header(client, "Content-Type", "application/json");
        esp_http_client_set_post_field(client, payload, strlen(payload));
    }

    if (out && out_size > 0) out[0] = '\0';

    esp_err_t err = ESP_FAIL;
    int status = 0;

    if (method == HTTP_METHOD_GET) {
        err = esp_http_client_open(client, 0);
        if (err == ESP_OK) {
            int header_len = esp_http_client_fetch_headers(client);
            status = esp_http_client_get_status_code(client);

            if (header_len >= 0 && out && out_size > 1) {
                int total = 0;
                while (total < (int)out_size - 1) {
                    int r = esp_http_client_read(client, out + total, out_size - 1 - total);
                    if (r <= 0) break;
                    total += r;
                }
                out[total] = '\0';
            }
        } else {
            ESP_LOGE(TAG, "HTTP GET %s that bai: %s", path, esp_err_to_name(err));
        }
        esp_http_client_close(client);
    } else {
        err = esp_http_client_perform(client);
        status = esp_http_client_get_status_code(client);
        if (err != ESP_OK) {
            ESP_LOGE(TAG, "HTTP %d %s that bai: %s", method, path, esp_err_to_name(err));
        }
    }

    if (status_code) *status_code = status;
    esp_http_client_cleanup(client);
    return err;
}

static esp_err_t firebase_get_text(const char *path, char *out, size_t out_size)
{
    int status = 0;
    esp_err_t err = firebase_request(HTTP_METHOD_GET, path, NULL, out, out_size, &status);
    if (err != ESP_OK) return err;

    if (status != 200) {
        ESP_LOGE(TAG, "GET %s khong hop le, HTTP status=%d", path, status);
        if (out && out_size > 0) out[0] = '\0';
        return ESP_FAIL;
    }

    if (!out || out_size < 2 || out[0] == '\0' || strcmp(out, "null") == 0) {
        return ESP_FAIL;
    }

    return ESP_OK;
}

static esp_err_t firebase_patch_json(const char *path, const char *json_payload)
{
    int status = 0;
    esp_err_t err = firebase_request(HTTP_METHOD_PATCH, path, json_payload, NULL, 0, &status);
    if (err != ESP_OK) return err;

    if (status != 200) {
        ESP_LOGE(TAG, "PATCH %s khong hop le, HTTP status=%d", path, status);
        return ESP_FAIL;
    }

    return ESP_OK;
}

/* =====================================================
   FIREBASE SNAPSHOT
   ===================================================== */
static void firebase_read_snapshot(void)
{
    char body[1024];

    if (firebase_get_text(FB_ROOT_PATH, body, sizeof(body)) != ESP_OK) {
        return;
    }

    cJSON *root = cJSON_Parse(body);
    if (!root) {
        ESP_LOGE(TAG, "Khong parse duoc JSON smart_classroom");
        return;
    }

    cJSON *ai = cJSON_GetObjectItem(root, "ai");
    cJSON *control = cJSON_GetObjectItem(root, "control");

    float people = g_sensor.people;
    char mode_buf[16];
    int fan_manual = g_control.fan_manual;
    int light_manual = g_control.light_manual;

    strncpy(mode_buf, g_control.mode, sizeof(mode_buf) - 1);
    mode_buf[sizeof(mode_buf) - 1] = '\0';

    if (ai) {
        cJSON *people_item = cJSON_GetObjectItem(ai, "people_count");
        if (cJSON_IsNumber(people_item)) {
            people = (float)people_item->valuedouble;
            if (people < 0.0f) people = 0.0f;
        }
    }

    if (control) {
        cJSON *mode_item = cJSON_GetObjectItem(control, "mode");
        if (cJSON_IsString(mode_item) && mode_item->valuestring) {
            strncpy(mode_buf, mode_item->valuestring, sizeof(mode_buf) - 1);
            mode_buf[sizeof(mode_buf) - 1] = '\0';
            normalize_mode(mode_buf, sizeof(mode_buf));
        }

        cJSON *fan_item = cJSON_GetObjectItem(control, "fan_pwm_manual");
        if (cJSON_IsNumber(fan_item)) {
            fan_manual = clamp_int(fan_item->valueint, 0, 255);
        }

        cJSON *light_item = cJSON_GetObjectItem(control, "light_pwm_manual");
        if (cJSON_IsNumber(light_item)) {
            light_manual = clamp_int(light_item->valueint, 0, 255);
        }
    }

    xSemaphoreTake(g_lock, portMAX_DELAY);
    g_sensor.people = people;

    strncpy(g_control.mode, mode_buf, sizeof(g_control.mode) - 1);
    g_control.mode[sizeof(g_control.mode) - 1] = '\0';

    g_control.fan_manual = fan_manual;
    g_control.light_manual = light_manual;
    xSemaphoreGive(g_lock);

    cJSON_Delete(root);
}

static esp_err_t firebase_send_sensor_fast(void)
{
    char body[128];
    SensorData sensor_copy;

    xSemaphoreTake(g_lock, portMAX_DELAY);
    sensor_copy = g_sensor;
    xSemaphoreGive(g_lock);

    snprintf(body, sizeof(body),
             "{\"temperature\":%.2f,\"humidity\":%.2f,\"lux\":%.2f}",
             sensor_copy.temperature,
             sensor_copy.humidity,
             sensor_copy.lux);

    return firebase_patch_json(FB_SENSOR_ROOT_PATH, body);
}

static esp_err_t firebase_send_output_fast(void)
{
    char body[96];
    OutputData output_copy;

    xSemaphoreTake(g_lock, portMAX_DELAY);
    output_copy = g_output;
    xSemaphoreGive(g_lock);

    snprintf(body, sizeof(body),
             "{\"fan_pwm\":%d,\"light_pwm\":%d}",
             output_copy.fan_target,
             output_copy.light_target);

    return firebase_patch_json(FB_OUTPUT_ROOT_PATH, body);
}

/* =====================================================
   TASKS
   ===================================================== */
static void control_task(void *pvParameters)
{
    while (1) {
        firebase_read_snapshot();

        SensorData sensor_copy;
        ControlData control_copy;

        xSemaphoreTake(g_lock, portMAX_DELAY);
        sensor_copy = g_sensor;
        control_copy = g_control;
        xSemaphoreGive(g_lock);

        int new_fan_target = 0;
        int new_light_target = 0;

        if (strcmp(control_copy.mode, "manual") == 0) {
            new_fan_target = clamp_int(control_copy.fan_manual, 0, 255);
            new_light_target = clamp_int(control_copy.light_manual, 0, 255);
        } else {
            float fan_percent = fuzzy_fan_percent(sensor_copy.temperature,
                                                  sensor_copy.people,
                                                  sensor_copy.humidity);

            float led_percent = fuzzy_led_percent(sensor_copy.lux,
                                                  sensor_copy.people);

            new_fan_target = percent_to_pwm_for_fan(fan_percent);
            new_light_target = percent_to_pwm_for_led(led_percent);
        }

        xSemaphoreTake(g_lock, portMAX_DELAY);
        g_output.fan_target = new_fan_target;
        g_output.light_target = new_light_target;
        xSemaphoreGive(g_lock);

        vTaskDelay(pdMS_TO_TICKS(CONTROL_PERIOD_MS));
    }
}

static void apply_task(void *pvParameters)
{
    while (1) {
        int fan_target_local;
        int light_target_local;
        int led_current_local;
        int last_fan_applied_local;

        xSemaphoreTake(g_lock, portMAX_DELAY);
        fan_target_local = g_output.fan_target;
        light_target_local = g_output.light_target;
        led_current_local = g_output.led_current;
        last_fan_applied_local = g_output.last_fan_applied;
        xSemaphoreGive(g_lock);

        if (fan_target_local != last_fan_applied_local) {
            fan_apply_target(fan_target_local);
        }

        led_current_local = ramp_toward_target(led_current_local, light_target_local, 5);
        led_apply_immediate(led_current_local);

        xSemaphoreTake(g_lock, portMAX_DELAY);
        g_output.led_current = led_current_local;
        xSemaphoreGive(g_lock);

        vTaskDelay(pdMS_TO_TICKS(APPLY_PERIOD_MS));
    }
}

static void sensor_task(void *pvParameters)
{
    while (1) {
        float temp = 0.0f, hum = 0.0f, lux = 0.0f;

        esp_err_t dht_ret = dht11_read_retry(&temp, &hum);
        esp_err_t bh_ret  = bh1750_read_lux(&lux);

        xSemaphoreTake(g_lock, portMAX_DELAY);

        if (dht_ret == ESP_OK) {
            g_sensor.temperature = temp;
            g_sensor.humidity = hum;
        } else {
            ESP_LOGW(TAG, "DHT11 loi: %s", esp_err_to_name(dht_ret));
        }

        if (bh_ret == ESP_OK) {
            g_sensor.lux = lux;
        } else {
            ESP_LOGW(TAG, "BH1750 loi: %s", esp_err_to_name(bh_ret));
        }

        xSemaphoreGive(g_lock);

        vTaskDelay(pdMS_TO_TICKS(SENSOR_PERIOD_MS));
    }
}

static void firebase_output_task(void *pvParameters)
{
    int last_sent_fan = -1;
    int last_sent_light = -1;

    while (1) {
        int fan_now, light_now;

        xSemaphoreTake(g_lock, portMAX_DELAY);
        fan_now = g_output.fan_target;
        light_now = g_output.light_target;
        xSemaphoreGive(g_lock);

        if (fan_now != last_sent_fan || light_now != last_sent_light) {
            if (firebase_send_output_fast() == ESP_OK) {
                last_sent_fan = fan_now;
                last_sent_light = light_now;
            }
        }

        vTaskDelay(pdMS_TO_TICKS(OUTPUT_PUSH_PERIOD_MS));
    }
}

static void firebase_sensor_task(void *pvParameters)
{
    while (1) {
        if (firebase_send_sensor_fast() != ESP_OK) {
            ESP_LOGW(TAG, "Day sensor len Firebase that bai");
        }

        vTaskDelay(pdMS_TO_TICKS(SENSOR_PUSH_PERIOD_MS));
    }
}

/* =====================================================
   MAIN
   ===================================================== */
void app_main(void)
{
    esp_log_level_set("esp-x509-crt-bundle", ESP_LOG_WARN);

    esp_err_t ret = nvs_flash_init();
    if (ret == ESP_ERR_NVS_NO_FREE_PAGES || ret == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        ret = nvs_flash_init();
    }
    ESP_ERROR_CHECK(ret);

    g_lock = xSemaphoreCreateMutex();
    if (g_lock == NULL) {
        ESP_LOGE(TAG, "Khong tao duoc mutex");
        return;
    }

    pwm_init();
    ESP_ERROR_CHECK(bh1750_sensor_init());
    wifi_init_sta();

    xSemaphoreTake(g_lock, portMAX_DELAY);
    g_output.fan_target = 0;
    g_output.light_target = 0;
    g_output.led_current = 0;
    g_output.last_fan_applied = -1;
    g_output.fan_is_running = 0;
    xSemaphoreGive(g_lock);

    fan_apply_target(0);
    led_apply_immediate(0);

    xTaskCreate(control_task,          "control_task",          8192, NULL, 5, NULL);
    xTaskCreate(apply_task,            "apply_task",            4096, NULL, 4, NULL);
    xTaskCreate(sensor_task,           "sensor_task",           4096, NULL, 3, NULL);
    xTaskCreate(firebase_output_task,  "firebase_output_task",  6144, NULL, 3, NULL);
    xTaskCreate(firebase_sensor_task,  "firebase_sensor_task",  6144, NULL, 2, NULL);
}