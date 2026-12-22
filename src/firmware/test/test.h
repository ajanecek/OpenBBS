/*
 * OpenBBS firmware tests
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */
#ifndef _TEST_H_
#define _TEST_H_

#include <stdio.h>
#include <stdlib.h>

#define CHECK(cond) \
	do { if (!(cond)) { printf("%s:%d: failed: %s\n", __FILE__, __LINE__, #cond); exit(1); } } while (0)

#define CHECK_EQ(actual, expected) \
	do { long a_ = (long)(actual); long e_ = (long)(expected); if (a_ != e_) { \
		printf("%s:%d: failed: %s is %ld, expected %ld\n", __FILE__, __LINE__, #actual, a_, e_); exit(1); } } while (0)

#endif
