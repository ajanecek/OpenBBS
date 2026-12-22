/*
 * bbs-fw
 *
 * Copyright (C) Daniel Nilsson, 2022.
 * Modifications for OpenBBS Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */

#ifndef _SENSORS_H_
#define _SENSORS_H_

#include "intellisense.h"

#include <stdint.h>
#include <stdbool.h>

void sensors_init();
void sensors_process();

void pas_set_stop_delay(uint16_t delay_ms);
uint16_t pas_get_cadence_rpm_x10();
uint16_t pas_get_pulse_counter();
bool pas_is_pedaling_forwards();
bool pas_is_pedaling_backwards();
// Number of pulses pedaled in the given direction since pedaling started, zero when
// pedaling in the other direction or not at all. Direction and count are read together,
// use these instead of combining pas_is_pedaling_x() with pas_get_pulse_counter().
uint16_t pas_get_forward_pulses();
uint16_t pas_get_backward_pulses();

void speed_sensor_set_signals_per_rpm(uint8_t num_signals);
bool speed_sensor_is_moving();
uint16_t speed_sensor_get_rpm_x10();

int16_t temperature_contr_x100();
int16_t temperature_motor_x100();

bool brake_is_activated();
bool shift_sensor_is_activated();
void shift_sensor_set_debounce_ms(uint8_t ms);
// only available when built with DISPLAY_RANGE_FIELD_SHIFT_DIAG
uint8_t shift_sensor_diag_raw_low_percent();
uint8_t shift_sensor_diag_activation_count();

#endif
