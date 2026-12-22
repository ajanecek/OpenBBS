/*
 * OpenBBS firmware tests
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */

// Ride logic in app.c, run against simulated sensors and motor.

#include "../cfgstore.c"
#include "../app.c"
#include "test.h"

// ---- simulated hardware

static uint32_t now_ms;
static bool brake;
static uint8_t throttle;			// percent
static int16_t pedal_pulses;		// > 0 forwards, < 0 backwards, 0 not pedaling
static uint16_t cadence_rpm_x10;
static uint16_t speed_rpm_x10;
static int16_t temperature_x100;
static uint16_t battery_x10;
static bool shifting;

static uint8_t motor_current;
static uint8_t motor_speed;
static bool motor_enabled;

static bool throttle_fault;

uint32_t system_ms() { return now_ms; }

void eeprom_init() { }
bool eeprom_select_page(int p) { (void)p; return false; }
int eeprom_read_byte(int offset) { (void)offset; return -1; }
bool eeprom_erase_page() { return false; }
bool eeprom_write_byte(int offset, uint8_t value) { (void)offset; (void)value; return false; }
bool eeprom_end_write() { return true; }

void eventlog_write(uint8_t evt) { (void)evt; }
void eventlog_write_data(uint8_t evt, int16_t data) { (void)evt; (void)data; }
bool eventlog_is_enabled() { return false; }

bool brake_is_activated() { return brake; }
bool shift_sensor_is_activated() { return shifting; }
uint16_t pas_get_cadence_rpm_x10() { return pedal_pulses > 0 ? cadence_rpm_x10 : 0; }
uint16_t pas_get_pulse_counter() { return pedal_pulses < 0 ? -pedal_pulses : pedal_pulses; }
bool pas_is_pedaling_forwards() { return pedal_pulses > 0; }
bool pas_is_pedaling_backwards() { return pedal_pulses < 0; }
uint16_t pas_get_forward_pulses() { return pedal_pulses > 0 ? pedal_pulses : 0; }
uint16_t pas_get_backward_pulses() { return pedal_pulses < 0 ? -pedal_pulses : 0; }
bool speed_sensor_is_moving() { return speed_rpm_x10 > 0; }
uint16_t speed_sensor_get_rpm_x10() { return speed_rpm_x10; }
int16_t temperature_contr_x100() { return temperature_x100; }
int16_t temperature_motor_x100() { return temperature_x100; }

bool throttle_ok() { return !throttle_fault; }
uint8_t throttle_read() { return throttle; }
uint8_t throttle_map_response(uint8_t percent) { return percent; }

void lights_enable() { }
void lights_disable() { }
void lights_set(bool on) { (void)on; }

void motor_enable() { motor_enabled = true; }
void motor_disable() { motor_enabled = false; }
uint16_t motor_status() { return 0; }
void motor_set_target_speed(uint8_t percent) { motor_speed = percent; }
void motor_set_target_current(uint8_t percent) { motor_current = percent; }
uint16_t motor_get_battery_voltage_x10() { return battery_x10; }

// ---- helpers

#define LEVEL_PAS		3
#define LEVEL_THROTTLE	5
#define LEVEL_CRUISE	6
#define PAS_CURRENT		40
#define CRUISE_CURRENT	30

static uint16_t kph(uint8_t speed)
{
	return convert_wheel_speed_kph_to_rpm(speed) * 10;
}

// run the main loop for a while, as main.c does every 5 ms
static uint8_t run(uint16_t ms)
{
	for (uint16_t t = 0; t < ms; t += 5)
	{
		now_ms += 5;
		app_process();
		CHECK_EQ(motor_enabled, motor_current > 0);
	}

	return motor_current;
}

static void setup(uint8_t level)
{
	cfgstore_init();	// defaults, the simulated eeprom is not readable
	CHECK(cfgstore_validate_config(&g_config));

	g_config.max_speed_kph = 40;
	g_config.use_shift_sensor = 0;

	assist_level_t* l = &g_config.assist_levels[0][LEVEL_PAS];
	l->flags = ASSIST_FLAG_PAS | ASSIST_FLAG_THROTTLE;
	l->target_current_percent = PAS_CURRENT;
	l->max_throttle_current_percent = 100;
	l->max_cadence_percent = 100;
	l->max_speed_percent = 100;
	l->torque_amplification_factor_x10 = 0;

	l = &g_config.assist_levels[0][LEVEL_THROTTLE];
	l->flags = ASSIST_FLAG_THROTTLE;
	l->target_current_percent = 0;
	l->max_throttle_current_percent = 80;
	l->max_cadence_percent = 100;
	l->max_speed_percent = 50;

	l = &g_config.assist_levels[0][LEVEL_CRUISE];
	l->flags = ASSIST_FLAG_CRUISE;
	l->target_current_percent = CRUISE_CURRENT;
	l->max_throttle_current_percent = 0;
	l->max_cadence_percent = 100;
	l->max_speed_percent = 100;

	brake = false;
	throttle = 0;
	pedal_pulses = 0;
	cadence_rpm_x10 = 300;	// below the cadence where the "keep current" reduction starts
	speed_rpm_x10 = 0;
	temperature_x100 = 3000;
	battery_x10 = 520;
	shifting = false;
	throttle_fault = false;

	// a point in time after power on, also puts apart state kept from previous test
	now_ms += 60000;

	// static state in app.c carried over from the previous test settles with motor off
	g_config.assist_startup_level = 0;
	app_init();
	run(3000);
	CHECK_EQ(motor_current, 0);

	app_set_assist_level(level);
}

static void enable_pretension(uint8_t mode)
{
	g_config.use_pretension = 1;
	g_config.pretension_mode = mode;
	g_config.pretension_speed_cutoff_kph = 16;
	g_config.pretension_current_percent = 3;
	app_init();
	app_set_assist_level(LEVEL_PAS);
	run(1000);
}

// ---- tests

static void test_pas()
{
	setup(LEVEL_PAS);
	speed_rpm_x10 = kph(15);

	CHECK_EQ(run(500), 0);

	// pedaling does not start the motor until the start delay has passed
	pedal_pulses = g_config.pas_start_delay_pulses;
	CHECK_EQ(run(500), 0);

	// then current is ramped up to the level's target
	pedal_pulses = g_config.pas_start_delay_pulses + 1;
	uint8_t early = run(100);
	CHECK(early > 0 && early < PAS_CURRENT);
	CHECK_EQ(run(3000), PAS_CURRENT);
	CHECK_EQ(motor_speed, 100);

	// backwards does nothing
	pedal_pulses = -20;
	CHECK_EQ(run(1000), 0);

	// ramp down when pedaling stops takes a moment, but is short
	pedal_pulses = 20;
	CHECK_EQ(run(3000), PAS_CURRENT);
	pedal_pulses = 0;
	CHECK(run(10) > 0);
	CHECK_EQ(run(200), 0);

	// disabled level
	app_set_assist_level(0);
	pedal_pulses = 20;
	throttle = 100;
	CHECK_EQ(run(2000), 0);
}

static void test_brake()
{
	setup(LEVEL_PAS);
	speed_rpm_x10 = kph(15);
	pedal_pulses = 20;
	CHECK_EQ(run(3000), PAS_CURRENT);

	// cut at once, no ramp
	brake = true;
	CHECK_EQ(run(5), 0);
	CHECK_EQ(app_get_status_code(), STATUS_BRAKING);
	throttle = 100;
	CHECK_EQ(run(1000), 0);

	brake = false;
	CHECK(run(100) > 0);
	CHECK_EQ(app_get_status_code(), STATUS_NORMAL);
}

static void test_throttle()
{
	setup(LEVEL_PAS);
	speed_rpm_x10 = kph(15);

	// throttle is not ramped up
	throttle = 100;
	CHECK_EQ(run(5), 100);
	throttle = 50;
	CHECK(run(500) > 45 && motor_current < 55);
	throttle = 0;
	CHECK_EQ(run(500), 0);

	// level limits throttle current
	app_set_assist_level(LEVEL_THROTTLE);
	throttle = 100;
	CHECK_EQ(run(500), 80);
	pedal_pulses = 20;
	throttle = 0;
	CHECK_EQ(run(500), 0);
}

static void test_speed_limit()
{
	setup(LEVEL_PAS);
	pedal_pulses = 20;

	speed_rpm_x10 = kph(30);
	CHECK_EQ(run(3000), PAS_CURRENT);

	// reduced when approaching the limit, minimum current above it
	speed_rpm_x10 = kph(40);
	run(2000);
	CHECK(motor_current > 1 && motor_current < PAS_CURRENT);
	speed_rpm_x10 = kph(45);
	CHECK_EQ(run(2000), 1);

	speed_rpm_x10 = kph(30);
	CHECK_EQ(run(3000), PAS_CURRENT);

	// level with half the speed limit
	app_set_assist_level(LEVEL_THROTTLE);
	pedal_pulses = 0;
	throttle = 100;
	speed_rpm_x10 = kph(15);
	CHECK_EQ(run(2000), 80);
	speed_rpm_x10 = kph(25);
	CHECK_EQ(run(2000), 1);
}

static void test_limits()
{
	setup(LEVEL_PAS);
	speed_rpm_x10 = kph(15);
	throttle = 100;
	CHECK_EQ(run(1000), 100);

	// thermal
	temperature_x100 = (MAX_TEMPERATURE - MAX_TEMPERATURE_RAMP_DOWN_INTERVAL - 1) * 100;
	CHECK_EQ(run(1000), 100);
	temperature_x100 = MAX_TEMPERATURE * 100 - 250;
	run(1000);
	CHECK(motor_current < 100 && motor_current > MAX_TEMPERATURE_LOW_CURRENT_PERCENT);
	temperature_x100 = (MAX_TEMPERATURE + 10) * 100;
	CHECK_EQ(run(1000), MAX_TEMPERATURE_LOW_CURRENT_PERCENT);
	CHECK_EQ(app_get_status_code(), STATUS_ERROR_MOTOR_OVER_TEMP);
	temperature_x100 = 3000;
	CHECK_EQ(run(3000), 100);
}

// Must be the last test, the lowest voltage seen is kept until power off.
static void test_low_voltage()
{
	setup(LEVEL_PAS);
	speed_rpm_x10 = kph(15);
	throttle = 100;

	// no voltage reading yet after power on is not an empty battery
	battery_x10 = 0;
	run(1000);
	battery_x10 = 520;
	CHECK_EQ(run(1000), 100);

	// full power until the ramp down starts, 20% of the usable range above "empty"
	uint16_t full_x10 = EXPAND_U16(g_config.max_battery_x100v_u16h, g_config.max_battery_x100v_u16l) / 10 - g_config.low_cut_off_v * 10;
	battery_x10 = g_config.low_cut_off_v * 10 + full_x10 * (BATTERY_EMPTY_OFFSET_PERCENT + 19) / 100;
	CHECK_EQ(run(20000), 100);

	// reduced when the battery is getting empty
	uint16_t range_x10 = EXPAND_U16(g_config.max_battery_x100v_u16h, g_config.max_battery_x100v_u16l) / 10 - g_config.low_cut_off_v * 10;
	battery_x10 = g_config.low_cut_off_v * 10 + range_x10 * (BATTERY_EMPTY_OFFSET_PERCENT + 4) / 100;
	run(20000);
	CHECK(motor_current < 100 && motor_current > LVC_LOW_CURRENT_PERCENT);

	// lowest current from "empty" down to the cutoff voltage
	battery_x10 = g_config.low_cut_off_v * 10 + range_x10 * (BATTERY_EMPTY_OFFSET_PERCENT - 4) / 100;
	CHECK_EQ(run(20000), LVC_LOW_CURRENT_PERCENT);
	battery_x10 = g_config.low_cut_off_v * 10;
	CHECK_EQ(run(20000), LVC_LOW_CURRENT_PERCENT);
	battery_x10 = g_config.low_cut_off_v * 10 - 20;
	CHECK_EQ(run(20000), LVC_LOW_CURRENT_PERCENT);

	// voltage recovers without load, the limit stays
	battery_x10 = 520;
	CHECK_EQ(run(2000), LVC_LOW_CURRENT_PERCENT);
}

static void test_walk_mode()
{
	setup(LEVEL_PAS);
	app_set_assist_level(ASSIST_PUSH);
	CHECK_EQ(run(2000), 10);
	CHECK_EQ(motor_speed, 15);

	// throttle in walk mode does not replace the walk speed limit
	speed_rpm_x10 = kph(3);
	throttle = 100;
	run(1000);
	CHECK_EQ(motor_speed, 15);
	throttle = 0;
	speed_rpm_x10 = 0;

	// power is blocked for a second when leaving walk mode
	pedal_pulses = 20;
	app_set_assist_level(LEVEL_PAS);
	CHECK_EQ(run(900), 0);
	CHECK(run(1000) > 0);
}

static void test_pretension_coast()
{
	setup(LEVEL_PAS);
	enable_pretension(PRETENSION_MODE_COAST);

	speed_rpm_x10 = kph(14);
	CHECK_EQ(run(1000), 0);
	speed_rpm_x10 = kph(20);
	CHECK_EQ(run(1000), 3);

	// released a little below cutoff speed
	speed_rpm_x10 = kph(15);
	CHECK_EQ(run(1000), 3);
	speed_rpm_x10 = kph(13);
	CHECK_EQ(run(1000), 0);
	speed_rpm_x10 = kph(20);
	CHECK_EQ(run(1000), 3);

	// brake cancels, comes back after a delay
	brake = true;
	CHECK_EQ(run(5), 0);
	brake = false;
	CHECK_EQ(run(PRETENSION_BRAKE_RELEASE_DELAY_MS - 50), 0);
	CHECK_EQ(run(1000), 3);

	// pedaling takes over, pretension continues after
	pedal_pulses = 20;
	CHECK_EQ(run(3000), PAS_CURRENT);
	pedal_pulses = 0;
	CHECK_EQ(run(1000), 3);

	// not on disabled levels
	app_set_assist_level(0);
	CHECK_EQ(run(1000), 0);

	// requires speed sensor
	app_set_assist_level(LEVEL_PAS);
	CHECK_EQ(run(1000), 3);
	g_config.use_speed_sensor = 0;
	CHECK_EQ(run(1000), 0);
}

static void test_pretension_backpedal()
{
	setup(LEVEL_PAS);
	enable_pretension(PRETENSION_MODE_BACKPEDAL);

	// coasting does not start it
	speed_rpm_x10 = kph(20);
	CHECK_EQ(run(2000), 0);

	// a quarter turn backwards does
	pedal_pulses = -PRETENSION_BACKPEDAL_PAS_PULSES;
	CHECK_EQ(run(1000), 0);
	pedal_pulses = -(PRETENSION_BACKPEDAL_PAS_PULSES + 1);
	CHECK_EQ(run(1000), 3);
	pedal_pulses = 0;
	CHECK_EQ(run(5000), 3);

	// pedals moving forwards a little does not end it, pedaling does
	pedal_pulses = 2;
	CHECK_EQ(run(1000), 3);
	pedal_pulses = 20;
	CHECK_EQ(run(3000), PAS_CURRENT);
	pedal_pulses = 0;
	CHECK_EQ(run(2000), 0);

	// brake cancels, stays off after release
	pedal_pulses = -20;
	CHECK_EQ(run(1000), 3);
	pedal_pulses = 0;
	brake = true;
	CHECK_EQ(run(5), 0);
	brake = false;
	CHECK_EQ(run(5000), 0);

	// backpedal while braking does nothing, nor right after release
	brake = true;
	pedal_pulses = -20;
	CHECK_EQ(run(1000), 0);
	brake = false;
	CHECK_EQ(run(PRETENSION_BRAKE_RELEASE_DELAY_MS - 50), 0);
	pedal_pulses = 0;
	CHECK_EQ(run(2000), 0);

	// slowing down ends it
	pedal_pulses = -20;
	CHECK_EQ(run(1000), 3);
	pedal_pulses = 0;
	speed_rpm_x10 = kph(15);
	CHECK_EQ(run(1000), 3);
	speed_rpm_x10 = kph(13);
	CHECK_EQ(run(1000), 0);
	speed_rpm_x10 = kph(20);
	CHECK_EQ(run(2000), 0);

	// not started below cutoff speed
	speed_rpm_x10 = kph(15);
	pedal_pulses = -20;
	CHECK_EQ(run(1000), 0);
	pedal_pulses = 0;
	speed_rpm_x10 = kph(20);
	CHECK_EQ(run(1000), 0);

	// changing to a disabled level ends it
	pedal_pulses = -20;
	CHECK_EQ(run(1000), 3);
	pedal_pulses = 0;
	app_set_assist_level(0);
	CHECK_EQ(run(1000), 0);
	app_set_assist_level(LEVEL_PAS);
	CHECK_EQ(run(1000), 0);
}

static void test_cruise()
{
	setup(LEVEL_CRUISE);
	speed_rpm_x10 = kph(20);
	CHECK_EQ(run(1000), 0);

	// engaged by pedaling forwards with throttle above half
	pedal_pulses = CRUISE_ENGAGE_PAS_PULSES + 1;
	CHECK_EQ(run(1000), 0);
	throttle = 60;
	CHECK_EQ(run(3000), CRUISE_CURRENT);
	throttle = 0;
	pedal_pulses = 0;
	CHECK_EQ(run(3000), CRUISE_CURRENT);

	// touching throttle disengages
	throttle = 10;
	CHECK_EQ(run(1000), 0);
	throttle = 0;
	CHECK_EQ(run(1000), 0);

	// backpedal disengages
	pedal_pulses = 20;
	throttle = 60;
	CHECK_EQ(run(3000), CRUISE_CURRENT);
	throttle = 0;
	pedal_pulses = -(CRUISE_DISENGAGE_PAS_PULSES + 1);
	CHECK_EQ(run(1000), 0);
	pedal_pulses = 0;
	CHECK_EQ(run(1000), 0);

	// brake disengages
	pedal_pulses = 20;
	throttle = 60;
	CHECK_EQ(run(3000), CRUISE_CURRENT);
	throttle = 0;
	pedal_pulses = 0;
	brake = true;
	CHECK_EQ(run(5), 0);
	brake = false;
	CHECK_EQ(run(2000), 0);
}

// A faulted throttle input reads as full throttle.
static void test_throttle_fault()
{
	setup(LEVEL_PAS);
	speed_rpm_x10 = kph(15);
	throttle_fault = true;
	throttle = 100;
	CHECK_EQ(run(2000), 0);
	pedal_pulses = 20;
	CHECK_EQ(run(3000), PAS_CURRENT);

	// cruise is disengaged and stays that way when the fault clears
	setup(LEVEL_CRUISE);
	speed_rpm_x10 = kph(20);
	pedal_pulses = 20;
	throttle = 60;
	CHECK_EQ(run(3000), CRUISE_CURRENT);
	throttle = 0;
	pedal_pulses = 0;
	CHECK_EQ(run(1000), CRUISE_CURRENT);
	throttle_fault = true;
	throttle = 100;
	CHECK_EQ(run(1000), 0);
	throttle_fault = false;
	throttle = 0;
	CHECK_EQ(run(3000), 0);
}

static void test_pretension_standstill()
{
	setup(LEVEL_PAS);
	enable_pretension(PRETENSION_MODE_COAST);
	g_config.pretension_speed_cutoff_kph = 0;
	app_init();
	app_set_assist_level(LEVEL_PAS);

	CHECK_EQ(run(2000), 0);
	speed_rpm_x10 = kph(5);
	CHECK_EQ(run(1000), 3);
	speed_rpm_x10 = 0;
	CHECK_EQ(run(1000), 0);
}

static void test_cruise_with_pretension()
{
	setup(LEVEL_CRUISE);
	enable_pretension(PRETENSION_MODE_BACKPEDAL);
	app_set_assist_level(LEVEL_CRUISE);
	speed_rpm_x10 = kph(20);

	pedal_pulses = 20;
	throttle = 60;
	CHECK_EQ(run(3000), CRUISE_CURRENT);
	throttle = 0;

	// backpedal disengages cruise and starts pretension
	pedal_pulses = -20;
	CHECK_EQ(run(1000), 3);
	pedal_pulses = 0;
	CHECK_EQ(run(2000), 3);
	brake = true;
	CHECK_EQ(run(5), 0);
	brake = false;
	CHECK_EQ(run(2000), 0);

	// coast mode: applied while cruise is disengaged
	g_config.pretension_mode = PRETENSION_MODE_COAST;
	CHECK_EQ(run(1000), 3);
}

int main(int argc, char** argv)
{
	test_pas();
	test_brake();
	test_throttle();
	test_speed_limit();
	test_limits();
	test_walk_mode();
	test_pretension_coast();
	test_pretension_backpedal();
	test_cruise();
	test_throttle_fault();
	test_pretension_standstill();
	test_cruise_with_pretension();
	test_low_voltage();

	printf("test_app %s: ok\n", argc > 1 ? argv[1] : "");
	return 0;
}
