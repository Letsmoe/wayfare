/*
** Wayfare's canonical value encoding, the C half. The Kotlin half is ValueCodec in :engine; both
** must produce identical bytes for identical values, because state hashes are computed over them.
**
**   0x00                 nil
**   0x01 / 0x02          false / true
**   0x03 + 8 bytes       integer, big-endian two's complement
**   0x04 + u32 + bytes   string, big-endian length, raw bytes
**   0x05 + u32 + pairs   table, big-endian pair count, then key and value per pair
**
** Table keys are integers or strings. Pairs are sorted: integers ascending first, then strings
** by bytes. Floats, functions, userdata, tables with metatables and nesting deeper than
** WF_MAX_DEPTH are refused, so a state that encodes is a state every device can reproduce.
*/
#ifndef WF_CODEC_H
#define WF_CODEC_H

#include <stddef.h>
#include "lua.h"

#define WF_MAX_DEPTH 64

typedef struct {
  unsigned char *data;
  size_t size;
  size_t capacity;
} WfBuffer;

/*
** Encodes the value at stack index idx into buf. On failure returns 0 and leaves a message in
** error (which has room for error_size bytes); the buffer contents are then unspecified.
*/
int wf_encode(lua_State *L, int idx, WfBuffer *buf, char *error, size_t error_size);

/*
** Decodes one value and pushes it. Returns 0 and pushes nothing if the bytes are malformed or
** have trailing data. Runs inside a protected call: it allocates through Lua.
*/
int wf_decode(lua_State *L, const unsigned char *data, size_t size);

void wf_buffer_free(WfBuffer *buf);

#endif
