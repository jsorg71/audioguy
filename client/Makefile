COMMON = ../common
COMMON_HDRS = $(COMMON)/audioguy.h $(COMMON)/audioguy_net.h \
              $(COMMON)/audioguy_pa.h $(COMMON)/audioguy_opus.h

OBJS = audioguy_client.o audioguy_net.o audioguy_pa.o audioguy_opus.o

CFLAGS += -Wall -O2 -I$(COMMON) \
          $(shell pkg-config --cflags libpulse-simple opus)
LDLIBS += $(shell pkg-config --libs libpulse-simple opus) -lpthread

all: audioguy-client

audioguy-client: $(OBJS)
	$(CC) $(LDFLAGS) -o $@ $(OBJS) $(LDLIBS)

audioguy_client.o: audioguy_client.c $(COMMON_HDRS)
	$(CC) $(CFLAGS) -c -o $@ $<

%.o: $(COMMON)/%.c $(COMMON_HDRS)
	$(CC) $(CFLAGS) -c -o $@ $<

clean:
	rm -f $(OBJS) audioguy-client

.PHONY: all clean
