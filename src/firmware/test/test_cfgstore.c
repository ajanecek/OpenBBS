/*
 * OpenBBS firmware tests
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */

// Config storage: defaults, validation and upgrade of config stored by older versions.

#include "../cfgstore.c"
#include "test.h"

// eeprom, two pages as on the controllers
#define PAGE_SIZE 512
static uint8_t eeprom[2][PAGE_SIZE];
static int page;
static bool fail_writes;

void eeprom_init() { }
bool eeprom_select_page(int p) { page = p; return p == 0 || p == 1; }
int eeprom_read_byte(int offset) { return offset < PAGE_SIZE ? eeprom[page][offset] : -1; }
bool eeprom_erase_page() { if (fail_writes) return false; memset(eeprom[page], 0xff, PAGE_SIZE); return true; }
bool eeprom_write_byte(int offset, uint8_t value) { if (fail_writes) return false; eeprom[page][offset] = value; return true; }
bool eeprom_end_write() { return true; }

void eventlog_write(uint8_t evt) { (void)evt; }

static void erase_all()
{
	memset(eeprom, 0xff, sizeof(eeprom));
	memset(&g_config, 0xaa, sizeof(g_config));
	fail_writes = false;
}

static void store(int p, uint8_t version, const uint8_t* data, uint8_t size)
{
	uint8_t checksum = 0;
	for (uint8_t i = 0; i < size; ++i)
	{
		eeprom[p][3 + i] = data[i];
		checksum += data[i];
	}
	eeprom[p][0] = version;
	eeprom[p][1] = size;
	eeprom[p][2] = checksum;
}

// config with a distinct value in every byte which is still valid
static void fill_sample(config_t* cfg)
{
	uint8_t* p = (uint8_t*)cfg;

	erase_all();
	cfgstore_init();
	*cfg = g_config;

	for (uint8_t i = offsetof(config_t, assist_levels); i < sizeof(config_t); ++i)
	{
		p[i] = (uint8_t)(i % 90);
	}

	cfg->max_current_amps = 17;
	cfg->current_ramp_amps_s = 12;
	cfg->low_cut_off_v = 41;
	cfg->max_speed_kph = 61;
	cfg->use_pretension = 1;
	cfg->pretension_speed_cutoff_kph = 19;
	cfg->pretension_current_percent = 5;
	cfg->pretension_mode = PRETENSION_MODE_BACKPEDAL;
	cfg->wheel_size_inch_x10_u16l = (uint8_t)275;
	cfg->wheel_size_inch_x10_u16h = (uint8_t)(275 >> 8);
	cfg->speed_sensor_signals = 6;
	cfg->pas_start_delay_pulses = 7;
	cfg->shift_sensor_debounce_ms = 14;
	cfg->assist_startup_level = 4;

	CHECK(cfgstore_validate_config(cfg));
}

// layout of older versions: the settings added later are missing
static uint8_t remove_additions(const config_t* cfg, uint8_t version, uint8_t* out)
{
	uint8_t size = 0;
	const uint8_t* p = (const uint8_t*)cfg;

	for (uint8_t i = 0; i < sizeof(config_t); ++i)
	{
		if (version < 8 && i == offsetof(config_t, pretension_mode)) continue;
		if (version < 7 && i == offsetof(config_t, pretension_current_percent)) continue;
		out[size++] = p[i];
	}

	return size;
}

static void test_defaults()
{
	erase_all();
	cfgstore_init();

	CHECK_EQ(eeprom[0][0], CONFIG_VERSION);
	CHECK_EQ(eeprom[0][1], sizeof(config_t));
	CHECK(cfgstore_validate_config(&g_config));
	CHECK_EQ(g_config.use_pretension, 0);
	CHECK_EQ(g_config.pretension_mode, PRETENSION_MODE_COAST);
	CHECK_EQ(g_config.pretension_current_percent, PRETENSION_CURRENT_PERCENT);
	CHECK_EQ(g_config.assist_levels[0][0].flags, 0);
	CHECK_EQ(g_config.assist_levels[0][3].flags & ASSIST_FLAG_PAS, ASSIST_FLAG_PAS);
	CHECK_EQ(g_config.assist_levels[1][3].flags, 0);
	CHECK_EQ(eeprom[1][0], PSTATE_VERSION);
}

static void test_round_trip()
{
	config_t sample;
	fill_sample(&sample);

	g_config = sample;
	CHECK(cfgstore_save_config());
	memset(&g_config, 0, sizeof(g_config));
	cfgstore_init();
	CHECK(memcmp(&g_config, &sample, sizeof(config_t)) == 0);

	// corrupted data is replaced by defaults
	eeprom[0][3 + 20] ^= 0x01;
	cfgstore_init();
	CHECK_EQ(g_config.max_current_amps == sample.max_current_amps, 0);
	CHECK_EQ(g_config.pretension_mode, PRETENSION_MODE_COAST);
}

static void test_upgrade()
{
	config_t sample;
	config_t expected;
	uint8_t old[sizeof(config_t)];
	uint8_t size;

	fill_sample(&sample);

	// version 7, OpenBBS 1.1
	size = remove_additions(&sample, 7, old);
	CHECK_EQ(size, sizeof(config_t) - 1);
	erase_all();
	store(0, 7, old, size);
	cfgstore_init();
	expected = sample;
	expected.pretension_mode = PRETENSION_MODE_COAST;
	CHECK(memcmp(&g_config, &expected, sizeof(config_t)) == 0);
	// stored again in current version
	CHECK_EQ(eeprom[0][0], CONFIG_VERSION);
	CHECK_EQ(eeprom[0][1], sizeof(config_t));
	memset(&g_config, 0, sizeof(g_config));
	cfgstore_init();
	CHECK(memcmp(&g_config, &expected, sizeof(config_t)) == 0);

	// version 6, OpenBBS 1.0
	size = remove_additions(&sample, 6, old);
	CHECK_EQ(size, sizeof(config_t) - 2);
	erase_all();
	store(0, 6, old, size);
	cfgstore_init();
	expected.pretension_current_percent = PRETENSION_CURRENT_PERCENT;
	CHECK(memcmp(&g_config, &expected, sizeof(config_t)) == 0);
	CHECK_EQ(eeprom[0][0], CONFIG_VERSION);

	// upgraded config is used even if it can not be stored
	erase_all();
	store(0, 7, old, remove_additions(&sample, 7, old));
	fail_writes = true;
	cfgstore_init();
	CHECK_EQ(g_config.max_current_amps, sample.max_current_amps);
	CHECK_EQ(eeprom[0][0], 7);
}

static void test_upgrade_rejected()
{
	config_t sample;
	uint8_t old[sizeof(config_t)];
	uint8_t size;

	fill_sample(&sample);

	// wrong checksum
	size = remove_additions(&sample, 7, old);
	erase_all();
	store(0, 7, old, size);
	eeprom[0][2] ^= 0x10;
	cfgstore_init();
	CHECK_EQ(g_config.max_current_amps == sample.max_current_amps, 0);
	CHECK_EQ(eeprom[0][0], CONFIG_VERSION);

	// wrong length for version
	erase_all();
	store(0, 7, old, size - 1);
	cfgstore_init();
	CHECK_EQ(g_config.max_current_amps == sample.max_current_amps, 0);

	// versions which can not be upgraded: upstream bbs-fw and newer than this firmware
	erase_all();
	store(0, 5, old, size - 2);
	cfgstore_init();
	CHECK_EQ(g_config.max_current_amps == sample.max_current_amps, 0);

	erase_all();
	store(0, CONFIG_VERSION + 1, (const uint8_t*)&sample, sizeof(config_t));
	cfgstore_init();
	CHECK_EQ(g_config.max_current_amps == sample.max_current_amps, 0);

	// old config with a value this version does not accept
	sample.max_current_amps = MAX_CURRENT_LIMIT_AMPS + 1;
	size = remove_additions(&sample, 7, old);
	erase_all();
	store(0, 7, old, size);
	cfgstore_init();
	CHECK(g_config.max_current_amps <= MAX_CURRENT_LIMIT_AMPS);
	CHECK_EQ(g_config.max_speed_kph == sample.max_speed_kph, 0);
}

static void test_validation()
{
	config_t cfg;
	fill_sample(&cfg);

#define REJECTED(change) do { config_t c = cfg; change; CHECK(!cfgstore_validate_config(&c)); } while (0)
#define ACCEPTED(change) do { config_t c = cfg; change; CHECK(cfgstore_validate_config(&c)); } while (0)

	REJECTED(c.max_current_amps = 0);
	REJECTED(c.max_current_amps = MAX_CURRENT_LIMIT_AMPS + 1);
	ACCEPTED(c.max_current_amps = MAX_CURRENT_LIMIT_AMPS);
	REJECTED(c.current_ramp_amps_s = 0);
	REJECTED(c.low_cut_off_v = 0);
	REJECTED(c.low_cut_off_v = 55);
	REJECTED(c.speed_sensor_signals = 0);
	REJECTED(c.wheel_size_inch_x10_u16l = 99; c.wheel_size_inch_x10_u16h = 0);
	REJECTED(c.shift_sensor_debounce_ms = 0);
	REJECTED(c.shift_sensor_debounce_ms = 26);
	REJECTED(c.pretension_current_percent = 0);
	REJECTED(c.pretension_current_percent = PRETENSION_CURRENT_LIMIT_PERCENT + 1);
	ACCEPTED(c.pretension_mode = PRETENSION_MODE_COAST);
	ACCEPTED(c.pretension_mode = PRETENSION_MODE_BACKPEDAL);
	REJECTED(c.pretension_mode = PRETENSION_MODE_BACKPEDAL + 1);
	REJECTED(c.assist_startup_level = 10);
	REJECTED(c.throttle_start_percent = 101);
	REJECTED(c.throttle_global_spd_lim_percent = 101);
	ACCEPTED(c.assist_levels[1][9].target_current_percent = 100);
	REJECTED(c.assist_levels[0][0].target_current_percent = 101);
	REJECTED(c.assist_levels[1][9].max_throttle_current_percent = 101);
	REJECTED(c.assist_levels[1][9].max_cadence_percent = 101);
	REJECTED(c.assist_levels[0][4].max_speed_percent = 101);
	REJECTED(c.throttle_end_voltage_mv_u16l = c.throttle_start_voltage_mv_u16l; c.throttle_end_voltage_mv_u16h = c.throttle_start_voltage_mv_u16h);
}

int main(int argc, char** argv)
{
	test_defaults();
	test_round_trip();
	test_upgrade();
	test_upgrade_rejected();
	test_validation();

	printf("test_cfgstore %s: ok\n", argc > 1 ? argv[1] : "");
	return 0;
}
