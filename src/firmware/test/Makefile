# Tests of the hardware independent firmware code, built and run on the development
# machine with the host C compiler (not SDCC):
#
#   make -C src/firmware/test
#
# __SDCC is defined to keep intellisense.h from replacing bool with uint8_t.

CC ?= cc
CFLAGS = -std=c99 -Wall -Wno-strict-prototypes -Wno-deprecated-non-prototype -Wno-unknown-warning-option -D__SDCC -I..

TARGETS = BBS02 BBSHD
TESTS = test_cfgstore test_app

.PHONY: all clean

all:
	@mkdir -p build
	@for target in $(TARGETS); do \
		for test in $(TESTS); do \
			$(CC) $(CFLAGS) -D$$target -o build/$$test-$$target $$test.c || exit 1; \
			./build/$$test-$$target $$target || exit 1; \
		done; \
	done

clean:
	rm -rf build
