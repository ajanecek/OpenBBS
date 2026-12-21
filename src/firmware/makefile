.PHONY: all clean

ifeq '$(findstring ;,$(PATH))' ';'
	UNAME := Windows
else
	UNAME := $(shell uname 2>/dev/null || echo Unknown)
endif

# Select target controller (normally done from cmd line):
#TARGET_CONTROLLER = BBSHD
#TARGET_CONTROLLER = BBS02
#TARGET_CONTROLLER = TSDZ2

# Compiler
CC = sdcc

# Target name
TARGET = bbs-fw

MAINSRC = main.c
SUBDIRS = 
		
CFLAGS = -Ddouble=float --std-c99 -D$(TARGET_CONTROLLER)
	
# Diagnostics build, shows shift sensor input statistics in display range field (BBS02/BBSHD)
ifdef SHIFT_DIAG
	CFLAGS += -DDISPLAY_RANGE_FIELD_DATA=3
endif
# Target Specific
ifeq ($(TARGET_CONTROLLER), BBSHD)
	CFLAGS += -mmcs51 --model-large --xram-size 3840	
	SUBDIRS += bbsx	
endif

ifeq ($(TARGET_CONTROLLER), BBS02)
	CFLAGS += -mmcs51 --model-large --xram-size 1792
	SUBDIRS += bbsx
endif

ifeq ($(TARGET_CONTROLLER), TSDZ2)
	CFLAGS += -mstm8
	SUBDIRS += tsdz2
endif


	
INCS = $(wildcard *.h $(foreach fd, $(SUBDIRS), $(fd)/*.h))
SRCS = $(filter-out main.c, $(wildcard *.c $(foreach fd, $(SUBDIRS), $(fd)/*.c)))
RELS := $(SRCS:.c=.rel)

INC_DIRS = -I./ $(addprefix -I, $(SUBDIRS))


all: precheck $(TARGET) hex
	
$(TARGET): $(MAINSRC) $(RELS)
	$(CC) -o $(TARGET).ihx $(INC_DIRS) $(CFLAGS) $(MAINSRC) $(RELS)

%.rel: %.c $(INCS)
	$(CC) -o $@ -c $(INC_DIRS) $(CFLAGS) $<

echo:
	$(info SRCS: $(SRCS))
	$(info RELS: $(RELS))
	$(info INCS: $(INCS))

precheck:
ifndef TARGET_CONTROLLER
	$(info TARGET_CONTROLLER is not specified.)
	$(info Set to one of [BBSHD, BBS02, TSDZ2])
	$(info Example:)
	$(info $(null)  make all TARGET_CONTROLLER=BBSHD)
	$(error )
endif
	$(info Building bbs-fw for $(TARGET_CONTROLLER))

hex:
ifeq ($(UNAME), Windows)
	@cmd /C tohex.bat
else
	@packihx bbs-fw.ihx > bbs-fw.hex
endif
	
clean:
ifeq ($(UNAME), Windows)
	@cmd /C clean.bat
else
	@rm -f $(foreach d, . bbsx tsdz2, $(foreach e, hex ihx asm rel lk lst rst sym cdb map elf adb mem, $(d)/*.$(e)))
endif
	$(info Clean Finished)

.PHONY = all hex clean precheck echo
.SUFFIXES: .c .rel
