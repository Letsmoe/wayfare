/*
** Canonical encoding of Lua values. Format and rules: wf_codec.h.
**
** One rule needs explaining: a table's integer keys must be exactly 1..n. Lua's length operator
** is only well defined on such sequences; on a table with holes its result depends on the
** table's internal layout, which differs between a table built step by step and the same table
** decoded from a snapshot. Banning holes makes `#t` identical on every device. Maps keyed by
** numbers use string keys instead.
*/
#include "wf_codec.h"

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "lauxlib.h"

enum { TAG_NIL = 0, TAG_FALSE = 1, TAG_TRUE = 2, TAG_INTEGER = 3, TAG_STRING = 4, TAG_TABLE = 5 };

/* ---------------------------------------------------------------- buffer */

static int buffer_reserve(WfBuffer *buf, size_t extra) {
  if (buf->size + extra <= buf->capacity) return 1;
  size_t capacity = buf->capacity == 0 ? 256 : buf->capacity;
  while (capacity < buf->size + extra) capacity *= 2;
  unsigned char *data = realloc(buf->data, capacity);
  if (data == NULL) return 0;
  buf->data = data;
  buf->capacity = capacity;
  return 1;
}

static int put_byte(WfBuffer *buf, unsigned char byte) {
  if (!buffer_reserve(buf, 1)) return 0;
  buf->data[buf->size++] = byte;
  return 1;
}

static int put_u32(WfBuffer *buf, uint32_t value) {
  if (!buffer_reserve(buf, 4)) return 0;
  for (int shift = 24; shift >= 0; shift -= 8) buf->data[buf->size++] = (unsigned char)(value >> shift);
  return 1;
}

static int put_i64(WfBuffer *buf, lua_Integer value) {
  if (!buffer_reserve(buf, 8)) return 0;
  uint64_t bits = (uint64_t)value;
  for (int shift = 56; shift >= 0; shift -= 8) buf->data[buf->size++] = (unsigned char)(bits >> shift);
  return 1;
}

static int put_bytes(WfBuffer *buf, const char *bytes, size_t len) {
  if (len > UINT32_MAX || !put_u32(buf, (uint32_t)len) || !buffer_reserve(buf, len)) return 0;
  memcpy(buf->data + buf->size, bytes, len);
  buf->size += len;
  return 1;
}

void wf_buffer_free(WfBuffer *buf) {
  free(buf->data);
  buf->data = NULL;
  buf->size = buf->capacity = 0;
}

/* ---------------------------------------------------------------- encode */

typedef struct {
  const char *bytes;
  size_t len;
} StringKey;

static int compare_integers(const void *a, const void *b) {
  lua_Integer x = *(const lua_Integer *)a, y = *(const lua_Integer *)b;
  return (x > y) - (x < y);
}

static int compare_strings(const void *a, const void *b) {
  const StringKey *x = a, *y = b;
  size_t common = x->len < y->len ? x->len : y->len;
  int order = memcmp(x->bytes, y->bytes, common);
  if (order != 0) return order;
  return (x->len > y->len) - (x->len < y->len);
}

/* Prefixes the error with the key under which it happened, so authors see e.g. "players.ab.score". */
static void prefix_error(char *error, size_t error_size, const char *prefix) {
  char rest[512];
  snprintf(rest, sizeof rest, "%s", error);
  snprintf(error, error_size, "%s%s", prefix, rest);
}

static int encode_value(lua_State *L, int idx, WfBuffer *buf, int depth, char *error, size_t error_size);

static int encode_table(lua_State *L, int idx, WfBuffer *buf, int depth, char *error, size_t error_size) {
  if (depth > WF_MAX_DEPTH) {
    snprintf(error, error_size, ": nested deeper than %d levels (is there a cycle?)", WF_MAX_DEPTH);
    return 0;
  }
  if (lua_getmetatable(L, idx)) {
    lua_pop(L, 1);
    snprintf(error, error_size, ": tables with metatables cannot be stored");
    return 0;
  }
  if (!lua_checkstack(L, 4)) {
    snprintf(error, error_size, ": Lua stack exhausted");
    return 0;
  }

  size_t int_count = 0, str_count = 0, capacity = 8;
  lua_Integer *ints = malloc(capacity * sizeof *ints);
  StringKey *strs = malloc(capacity * sizeof *strs);
  int ok = ints != NULL && strs != NULL;
  if (!ok) snprintf(error, error_size, ": out of memory while encoding");

  lua_pushnil(L);
  while (ok && lua_next(L, idx) != 0) {
    lua_pop(L, 1); /* the value; looked up again in sorted order below */
    if (int_count + 1 > capacity || str_count + 1 > capacity) {
      capacity *= 2;
      lua_Integer *more_ints = realloc(ints, capacity * sizeof *ints);
      if (more_ints != NULL) ints = more_ints;
      StringKey *more_strs = realloc(strs, capacity * sizeof *strs);
      if (more_strs != NULL) strs = more_strs;
      if (more_ints == NULL || more_strs == NULL) {
        snprintf(error, error_size, ": out of memory while encoding");
        ok = 0;
        break;
      }
    }
    int key_type = lua_type(L, -1);
    if (key_type == LUA_TNUMBER && lua_isinteger(L, -1)) {
      ints[int_count++] = lua_tointeger(L, -1);
    } else if (key_type == LUA_TSTRING) {
      /* The table keeps the key alive, so its bytes stay valid while we encode. */
      strs[str_count].bytes = lua_tolstring(L, -1, &strs[str_count].len);
      str_count++;
    } else {
      snprintf(error, error_size, ": keys must be integers or strings, found a %s key", luaL_typename(L, -1));
      ok = 0;
    }
  }
  /* On failure lua_next may leave a key on the stack; wf_encode restores the stack top. */

  if (ok) {
    qsort(ints, int_count, sizeof *ints, compare_integers);
    qsort(strs, str_count, sizeof *strs, compare_strings);
    for (size_t i = 0; i < int_count; i++) {
      if (ints[i] != (lua_Integer)(i + 1)) {
        snprintf(error, error_size,
                 ": integer keys must be 1..n without holes (found key %lld); use string keys for maps",
                 (long long)ints[i]);
        ok = 0;
        break;
      }
    }
  }

  if (ok) ok = put_byte(buf, TAG_TABLE) && put_u32(buf, (uint32_t)(int_count + str_count));
  for (size_t i = 0; ok && i < int_count; i++) {
    lua_rawgeti(L, idx, ints[i]);
    ok = put_byte(buf, TAG_INTEGER) && put_i64(buf, ints[i]) &&
         encode_value(L, lua_gettop(L), buf, depth + 1, error, error_size);
    lua_pop(L, 1);
    if (!ok) {
      char prefix[48];
      snprintf(prefix, sizeof prefix, "[%lld]", (long long)ints[i]);
      prefix_error(error, error_size, prefix);
    }
  }
  for (size_t i = 0; ok && i < str_count; i++) {
    lua_pushlstring(L, strs[i].bytes, strs[i].len);
    lua_rawget(L, idx);
    ok = put_byte(buf, TAG_STRING) && put_bytes(buf, strs[i].bytes, strs[i].len) &&
         encode_value(L, lua_gettop(L), buf, depth + 1, error, error_size);
    lua_pop(L, 1);
    if (!ok) {
      char prefix[80];
      snprintf(prefix, sizeof prefix, ".%.*s", (int)(strs[i].len > 64 ? 64 : strs[i].len), strs[i].bytes);
      prefix_error(error, error_size, prefix);
    }
  }
  free(ints);
  free(strs);
  return ok;
}

static int encode_value(lua_State *L, int idx, WfBuffer *buf, int depth, char *error, size_t error_size) {
  switch (lua_type(L, idx)) {
    case LUA_TNIL:
      return put_byte(buf, TAG_NIL);
    case LUA_TBOOLEAN:
      return put_byte(buf, lua_toboolean(L, idx) ? TAG_TRUE : TAG_FALSE);
    case LUA_TNUMBER:
      if (!lua_isinteger(L, idx)) {
        snprintf(error, error_size,
                 ": floats cannot be stored (got %s); use integers, and // for division",
                 lua_tostring(L, idx));
        return 0;
      }
      return put_byte(buf, TAG_INTEGER) && put_i64(buf, lua_tointeger(L, idx));
    case LUA_TSTRING: {
      size_t len;
      const char *bytes = lua_tolstring(L, idx, &len);
      return put_byte(buf, TAG_STRING) && put_bytes(buf, bytes, len);
    }
    case LUA_TTABLE:
      return encode_table(L, idx, buf, depth, error, error_size);
    default:
      snprintf(error, error_size, ": a %s cannot be stored", luaL_typename(L, idx));
      return 0;
  }
}

int wf_encode(lua_State *L, int idx, WfBuffer *buf, char *error, size_t error_size) {
  int top = lua_gettop(L);
  int absolute = lua_absindex(L, idx);
  error[0] = '\0';
  int ok = encode_value(L, absolute, buf, 0, error, error_size);
  lua_settop(L, top);
  if (!ok) {
    if (error[0] == '\0') snprintf(error, error_size, ": out of memory while encoding");
    prefix_error(error, error_size, "value");
  }
  return ok;
}

/* ---------------------------------------------------------------- decode */

typedef struct {
  const unsigned char *data;
  size_t size;
  size_t pos;
} Reader;

static int read_byte(Reader *r, unsigned char *out) {
  if (r->pos >= r->size) return 0;
  *out = r->data[r->pos++];
  return 1;
}

static int read_u32(Reader *r, uint32_t *out) {
  if (r->size - r->pos < 4 || r->pos > r->size) return 0;
  uint32_t value = 0;
  for (int i = 0; i < 4; i++) value = (value << 8) | r->data[r->pos++];
  *out = value;
  return 1;
}

static int read_i64(Reader *r, lua_Integer *out) {
  if (r->size - r->pos < 8 || r->pos > r->size) return 0;
  uint64_t value = 0;
  for (int i = 0; i < 8; i++) value = (value << 8) | r->data[r->pos++];
  *out = (lua_Integer)value;
  return 1;
}

static int decode_value(lua_State *L, Reader *r, int depth);

static int decode_table(lua_State *L, Reader *r, int depth) {
  uint32_t count;
  if (depth > WF_MAX_DEPTH || !read_u32(r, &count) || !lua_checkstack(L, 4)) return 0;
  /* Pairs come sorted with the 1..n integers first, which sizes the array part like the original. */
  lua_newtable(L);
  int table = lua_gettop(L);
  lua_Integer expected_index = 1;
  int strings_started = 0;
  for (uint32_t i = 0; i < count; i++) {
    unsigned char key_tag;
    if (!read_byte(r, &key_tag)) return 0;
    if (key_tag == TAG_INTEGER) {
      lua_Integer key;
      if (strings_started || !read_i64(r, &key) || key != expected_index) return 0;
      expected_index++;
      if (!decode_value(L, r, depth + 1)) return 0;
      lua_rawseti(L, table, key);
    } else if (key_tag == TAG_STRING) {
      strings_started = 1;
      uint32_t len;
      if (!read_u32(r, &len) || r->size - r->pos < len) return 0;
      lua_pushlstring(L, (const char *)r->data + r->pos, len);
      r->pos += len;
      if (!decode_value(L, r, depth + 1)) return 0;
      lua_rawset(L, table);
    } else {
      return 0;
    }
  }
  return 1;
}

static int decode_value(lua_State *L, Reader *r, int depth) {
  unsigned char tag;
  if (!read_byte(r, &tag) || !lua_checkstack(L, 2)) return 0;
  switch (tag) {
    case TAG_NIL: lua_pushnil(L); return 1;
    case TAG_FALSE: lua_pushboolean(L, 0); return 1;
    case TAG_TRUE: lua_pushboolean(L, 1); return 1;
    case TAG_INTEGER: {
      lua_Integer value;
      if (!read_i64(r, &value)) return 0;
      lua_pushinteger(L, value);
      return 1;
    }
    case TAG_STRING: {
      uint32_t len;
      if (!read_u32(r, &len) || r->size - r->pos < len) return 0;
      lua_pushlstring(L, (const char *)r->data + r->pos, len);
      r->pos += len;
      return 1;
    }
    case TAG_TABLE: return decode_table(L, r, depth);
    default: return 0;
  }
}

int wf_decode(lua_State *L, const unsigned char *data, size_t size) {
  int top = lua_gettop(L);
  Reader reader = {data, size, 0};
  if (!decode_value(L, &reader, 0) || reader.pos != size) {
    lua_settop(L, top);
    return 0;
  }
  return 1;
}
