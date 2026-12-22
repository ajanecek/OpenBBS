/*
 * bbs-fw
 *
 * Copyright (C) Daniel Nilsson, 2022.
 * Modifications for OpenBBS Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */

#include "cfgstore.h"
#include "eeprom.h"
#include "eventlog.h"
#include "uart.h"
#include "fwconfig.h"
#include "util.h"

#include <string.h>
#include <stddef.h>

#define EEPROM_CONFIG_PAGE		0
#define EEPROM_PSTATE_PAGE		1

#define EEPROM_OK					0
#define EEPROM_ERROR_SELECT_PAGE	1
#define EEPROM_ERROR_READ			2
#define EEPROM_ERROR_VERSION		3
#define EEPROM_ERROR_LENGHT			4
#define EEPROM_ERROR_CHECKSUM		5
#define EEPROM_ERROR_ERASE			6
#define EEPROM_ERROR_WRITE			7

static const uint8_t default_current_limits[] = { 7, 10, 14, 19, 26, 36, 50, 70, 98 };

typedef struct
{
	uint8_t version;
	uint8_t length;
	uint8_t checksum;
} header_t;

// Settings added to config_t since the first OpenBBS release (config version 6).
// A config stored by an older OpenBBS version is upgraded by inserting the default
// value of every setting added after it, the other settings are kept.
//
// Listed in the order added. The offset is the position in the layout of the version
// which added the setting, each setting so far has been added below the previous one
// which makes that the same as its offset in config_t.
//
// When changing config_t: only add single byte settings, list them here, never remove
// or reorder existing ones.
typedef struct
{
	uint8_t version;
	uint8_t offset;
	uint8_t value;
} config_addition_t;

#define CONFIG_UPGRADE_MIN_VERSION	6

static const config_addition_t config_additions[] =
{
	{ 7, offsetof(config_t, pretension_current_percent), PRETENSION_CURRENT_PERCENT },
	{ 8, offsetof(config_t, pretension_mode), PRETENSION_MODE_COAST }
};

#define NUM_CONFIG_ADDITIONS	(sizeof(config_additions) / sizeof(config_additions[0]))

static header_t header;

config_t g_config;
pstate_t g_pstate;

static uint8_t read(uint8_t page, uint8_t version, uint8_t* dst, uint8_t size);
static uint8_t write(uint8_t page, uint8_t version, uint8_t* src, uint8_t size);

static bool read_config();
static bool upgrade_config();
static bool write_config();
static void load_default_config();

static bool read_pstate();
static bool write_pstate();
static void load_default_pstate();

bool cfgstore_validate_config(const config_t* cfg)
{
	// Reject values which would make the firmware malfunction (division by zero,
	// arithmetic overflow, out of bounds access) or exceed controller limits.
	// Limits here must not be stricter than those enforced by the config tool.

	uint16_t max_battery_x100v = EXPAND_U16(cfg->max_battery_x100v_u16h, cfg->max_battery_x100v_u16l);
	uint16_t wheel_size_inch_x10 = EXPAND_U16(cfg->wheel_size_inch_x10_u16h, cfg->wheel_size_inch_x10_u16l);
	uint16_t throttle_start_mv = EXPAND_U16(cfg->throttle_start_voltage_mv_u16h, cfg->throttle_start_voltage_mv_u16l);
	uint16_t throttle_end_mv = EXPAND_U16(cfg->throttle_end_voltage_mv_u16h, cfg->throttle_end_voltage_mv_u16l);

	if (cfg->max_current_amps < 1 || cfg->max_current_amps > MAX_CURRENT_LIMIT_AMPS)
	{
		return false;
	}

	if (cfg->current_ramp_amps_s < 1)
	{
		return false;
	}

	if (cfg->low_cut_off_v < 1 || max_battery_x100v > 10100 || max_battery_x100v <= cfg->low_cut_off_v * 100u)
	{
		return false;
	}

	if (wheel_size_inch_x10 < 100 || wheel_size_inch_x10 > 409)
	{
		return false;
	}

	if (cfg->speed_sensor_signals < 1)
	{
		return false;
	}

	if (throttle_end_mv > THROTTLE_END_VOLTAGE_LIMIT_MV || throttle_start_mv >= throttle_end_mv ||
		(throttle_end_mv - throttle_start_mv) < THROTTLE_MIN_RANGE_MV)
	{
		return false;
	}

	if (cfg->shift_sensor_debounce_ms < 1 || cfg->shift_sensor_debounce_ms > 25)
	{
		return false;
	}

	if (cfg->pretension_current_percent < 1 || cfg->pretension_current_percent > PRETENSION_CURRENT_LIMIT_PERCENT)
	{
		return false;
	}

	if (cfg->pretension_mode > PRETENSION_MODE_BACKPEDAL)
	{
		return false;
	}

	if (cfg->assist_startup_level > 9)
	{
		return false;
	}

	if (cfg->throttle_start_percent > 100 || cfg->throttle_global_spd_lim_percent > 100)
	{
		return false;
	}

	const assist_level_t* level = &cfg->assist_levels[0][0];
	for (uint8_t i = 0; i < 20; ++i)
	{
		if (level->target_current_percent > 100 || level->max_throttle_current_percent > 100 ||
			level->max_cadence_percent > 100 || level->max_speed_percent > 100)
		{
			return false;
		}

		++level;
	}

	return true;
}
void cfgstore_init()
{
	if (!read_config())
	{
		// Config stored by an older OpenBBS version is upgraded, anything else is replaced by defaults.
		if (upgrade_config() && cfgstore_validate_config(&g_config))
		{
			write_config();
		}
		else
		{
			cfgstore_reset_config();
		}
	}
	else if (!cfgstore_validate_config(&g_config))
	{
		eventlog_write(EVT_ERROR_CONFIG_INVALID);
		cfgstore_reset_config();
	}

	if (!read_pstate())
	{
		cfgstore_reset_pstate();
	}
}

bool cfgstore_reset_config()
{
	load_default_config();
	if (write_config())
	{
		eventlog_write(EVT_MSG_CONFIG_RESET);
		return true;
	}

	return false;
}

bool cfgstore_save_config()
{
	return write_config();
}

bool cfgstore_reset_pstate()
{
	load_default_pstate();
	return write_pstate();
}

bool cfgstore_save_pstate()
{
	return write_pstate();
}

static bool read_config()
{
	eventlog_write(EVT_MSG_CONFIG_READ_BEGIN);

	uint8_t res = read(EEPROM_CONFIG_PAGE, CONFIG_VERSION, (uint8_t*)&g_config, sizeof(config_t));
	switch (res)
	{
	default:
		eventlog_write(EVT_ERROR_EEPROM_READ);
		break;
	case EEPROM_ERROR_VERSION:
		eventlog_write(EVT_ERROR_EEPROM_VERIFY_VERSION);
		break;
	case EEPROM_ERROR_LENGHT:
	case EEPROM_ERROR_CHECKSUM:
		eventlog_write(EVT_ERROR_EEPROM_VERIFY_CHECKSUM);
		break;
	case EEPROM_OK:
		eventlog_write(EVT_MSG_CONFIG_READ_DONE);
		break;
	}

	return res == EEPROM_OK;
}

// Insert a byte in g_config holding size bytes, the bytes below move one position down.
static void insert_config_byte(uint8_t offset, uint8_t size, uint8_t value)
{
	uint8_t* ptr = (uint8_t*)&g_config + size;

	while (size > offset)
	{
		*ptr = *(ptr - 1);
		--ptr;
		--size;
	}

	*ptr = value;
}

static bool upgrade_config()
{
	uint8_t i;
	int data;

	// The stored header has not been verified at this point, the read may
	// have failed for any reason. Read it again to find the stored version.
	if (!eeprom_select_page(EEPROM_CONFIG_PAGE))
	{
		return false;
	}

	data = eeprom_read_byte(0);
	if (data < CONFIG_UPGRADE_MIN_VERSION || data >= CONFIG_VERSION)
	{
		return false;
	}

	uint8_t version = (uint8_t)data;
	uint8_t size = sizeof(config_t);
	for (i = 0; i < NUM_CONFIG_ADDITIONS; ++i)
	{
		if (config_additions[i].version > version)
		{
			--size;
		}
	}

	// verifies stored length and checksum
	if (read(EEPROM_CONFIG_PAGE, version, (uint8_t*)&g_config, size) != EEPROM_OK)
	{
		return false;
	}

	for (i = 0; i < NUM_CONFIG_ADDITIONS; ++i)
	{
		if (config_additions[i].version > version)
		{
			insert_config_byte(config_additions[i].offset, size, config_additions[i].value);
			++size;
		}
	}

	return true;
}

static bool write_config()
{
	eventlog_write(EVT_MSG_CONFIG_WRITE_BEGIN);

	uint8_t res = write(EEPROM_CONFIG_PAGE, CONFIG_VERSION, (uint8_t*)&g_config, sizeof(config_t));
	switch (res)
	{
	default:
		eventlog_write(EVT_ERROR_EEPROM_WRITE);
		break;
	case EEPROM_ERROR_ERASE:
		eventlog_write(EVT_ERROR_EEPROM_ERASE);
		break;
	case EEPROM_OK:
		eventlog_write(EVT_MSG_CONFIG_WRITE_DONE);
		break;
	}

	return res == EEPROM_OK;
}

static void load_default_config()
{
	g_config.use_freedom_units = 0;

#if defined(BBSHD)
	g_config.max_current_amps = 30;
#elif defined(BBS02)
	g_config.max_current_amps = 25;
#else
	g_config.max_current_amps = 20;
#endif

	g_config.current_ramp_amps_s = 10;
	g_config.max_battery_x100v_u16l = (uint8_t)5460;
	g_config.max_battery_x100v_u16h = (uint8_t)(5460 >> 8);
	g_config.low_cut_off_v = 42;

	g_config.use_speed_sensor = 1;
	g_config.use_shift_sensor = HAS_SHIFT_SENSOR_SUPPORT;
	g_config.use_push_walk = 1;
	g_config.use_pretension = 0;
	g_config.pretension_speed_cutoff_kph = 16;
	g_config.pretension_current_percent = PRETENSION_CURRENT_PERCENT;
	g_config.pretension_mode = PRETENSION_MODE_COAST;
	g_config.use_temperature_sensor = TEMPERATURE_SENSOR_CONTR | TEMPERATURE_SENSOR_MOTOR;

	g_config.lights_mode = LIGHTS_MODE_DEFAULT;

	g_config.wheel_size_inch_x10_u16l = (uint8_t)280;
	g_config.wheel_size_inch_x10_u16h = (uint8_t)(280 >> 8);

	g_config.speed_sensor_signals = 1;
	g_config.max_speed_kph = 100;

	g_config.pas_start_delay_pulses = 5;
	g_config.pas_stop_delay_x100s = 20;
	g_config.pas_keep_current_percent = 60;
	g_config.pas_keep_current_cadence_rpm = 40;

	g_config.throttle_start_voltage_mv_u16l = (uint8_t)1000;
	g_config.throttle_start_voltage_mv_u16h = (uint8_t)(1000 >> 8);
	g_config.throttle_end_voltage_mv_u16l = (uint8_t)3600;
	g_config.throttle_end_voltage_mv_u16h = (uint8_t)(3600 >> 8);
	g_config.throttle_start_percent = 1;
	g_config.throttle_global_spd_lim_opt = THROTTLE_GLOBAL_SPEED_LIMIT_DISABLED;
	g_config.throttle_global_spd_lim_percent = 100;

	g_config.shift_interrupt_duration_ms_u16l = (uint8_t)600;
	g_config.shift_interrupt_duration_ms_u16h = (uint8_t)(600 >> 8);
	g_config.shift_interrupt_current_threshold_percent = 10;
	g_config.shift_sensor_debounce_ms = SHIFT_SENSOR_DEBOUNCE_MS;

	g_config.walk_mode_data_display = WALK_MODE_DATA_SPEED;

	g_config.assist_mode_select = ASSIST_MODE_SELECT_OFF;
	g_config.assist_startup_level = 3;

	memset(&g_config.assist_levels, 0, 20 * sizeof(assist_level_t));

	for (uint8_t i = 0; i < 9; ++i)
	{
		g_config.assist_levels[0][i+1].flags = ASSIST_FLAG_PAS | ASSIST_FLAG_THROTTLE;
		g_config.assist_levels[0][i+1].max_cadence_percent = 100;
		g_config.assist_levels[0][i+1].max_speed_percent = 100;
		g_config.assist_levels[0][i+1].max_throttle_current_percent = 100;

		g_config.assist_levels[0][i+1].target_current_percent = default_current_limits[i];
		g_config.assist_levels[0][i+1].torque_amplification_factor_x10 = 0;
	}
}

static bool read_pstate()
{
	eventlog_write(EVT_MSG_PSTATE_READ_BEGIN);

	uint8_t res = read(EEPROM_PSTATE_PAGE, PSTATE_VERSION, (uint8_t*)&g_pstate, sizeof(pstate_t));
	switch (res)
	{
	default:
		eventlog_write(EVT_ERROR_EEPROM_READ);
		break;
	case EEPROM_ERROR_VERSION:
		eventlog_write(EVT_ERROR_EEPROM_VERIFY_VERSION);
		break;
	case EEPROM_ERROR_LENGHT:
	case EEPROM_ERROR_CHECKSUM:
		eventlog_write(EVT_ERROR_EEPROM_VERIFY_CHECKSUM);
		break;
	case EEPROM_OK:
		eventlog_write(EVT_MSG_PSTATE_READ_DONE);
		break;
	}

	return res == EEPROM_OK;
}

static bool write_pstate()
{
	eventlog_write(EVT_MSG_PSTATE_WRITE_BEGIN);

	uint8_t res = write(EEPROM_PSTATE_PAGE, PSTATE_VERSION, (uint8_t*)&g_pstate, sizeof(pstate_t));
	switch (res)
	{
	default:
		eventlog_write(EVT_ERROR_EEPROM_WRITE);
		break;
	case EEPROM_ERROR_ERASE:
		eventlog_write(EVT_ERROR_EEPROM_ERASE);
		break;
	case EEPROM_OK:
		eventlog_write(EVT_MSG_PSTATE_WRITE_DONE);
		break;
	}

	return res == EEPROM_OK;

}

static void load_default_pstate()
{
	g_pstate.adc_voltage_calibration_steps_x100_i16l = 0;
	g_pstate.adc_voltage_calibration_steps_x100_i16h = 0;
}

static uint8_t read(uint8_t page, uint8_t version, uint8_t* dst, uint8_t size)
{
	uint8_t read_offset = 0;
	uint8_t* ptr = 0;
	uint8_t i = 0;
	int data;

	if (!eeprom_select_page(page))
	{
		return EEPROM_ERROR_SELECT_PAGE;
	}

	ptr = (uint8_t*)&header;
	for (i = 0; i < sizeof(header_t); ++i)
	{
		data = eeprom_read_byte(read_offset);
		if (data < 0)
		{
			return EEPROM_ERROR_READ;
		}
		*ptr = (uint8_t)data;
		++read_offset;
		++ptr;
	}

	// verify header ok
	if (header.version != version)
	{
		return EEPROM_ERROR_VERSION;
	}

	if (header.length != size)
	{
		return EEPROM_ERROR_LENGHT;
	}

	uint8_t checksum = 0;

	ptr = dst;
	for (i = 0; i < size; ++i)
	{
		data = eeprom_read_byte(read_offset);
		if (data < 0)
		{
			return EEPROM_ERROR_READ;
		}

		checksum += (uint8_t)data;
		*ptr = (uint8_t)data;
		++read_offset;
		++ptr;
	}

	if (header.checksum != checksum)
	{
		return EEPROM_ERROR_CHECKSUM;
	}

	return EEPROM_OK;
}

static uint8_t write(uint8_t page, uint8_t version, uint8_t* src, uint8_t size)
{
	uint8_t write_offset = 0;
	uint8_t* ptr = 0;
	uint8_t i = 0;

	header.version = version;
	header.length = size;
	header.checksum = 0;

	if (!eeprom_select_page(page))
	{
		return EEPROM_ERROR_SELECT_PAGE;
	}

	if (!eeprom_erase_page())
	{
		return EEPROM_ERROR_ERASE;
	}

	write_offset += sizeof(header_t);

	ptr = src;
	for (i = 0; i < size; ++i)
	{
		if (!eeprom_write_byte(write_offset, *ptr))
		{
			eeprom_end_write();
			return EEPROM_ERROR_WRITE;
		}

		header.checksum += *ptr;
		++write_offset;
		++ptr;
	}

	write_offset = 0;
	ptr = (uint8_t*)&header;
	for (i = 0; i < sizeof(header_t); ++i)
	{
		if (!eeprom_write_byte(write_offset, *ptr))
		{
			eeprom_end_write();
			return EEPROM_ERROR_WRITE;
		}

		++write_offset;
		++ptr;
	}

	eeprom_end_write();

	return EEPROM_OK;
}
