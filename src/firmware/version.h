/*
 * bbs-fw
 *
 * Copyright (C) Daniel Nilsson, 2022.
 * Modifications for OpenBBS Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */

#ifndef _VERSION_H_
#define _VERSION_H_

#define VERSION_MAJOR		1
#define VERSION_MINOR		1
#define VERSION_PATCH		1

// OpenBBS is a fork of bbs-fw with its own version numbering and config layout.
// This flag is set in the controller type field of the firmware version response
// to let the config tool tell the two apart.
#define FW_VARIANT_OPENBBS	0x80


#if defined(BBSHD)
	#define CTRL_TYPE		1
#elif defined(BBS02)
	#define CTRL_TYPE		2
#elif defined(TSDZ2)
	#define CTRL_TYPE		3
#else
	#define CTRL_TYPE		0
#endif

#endif
