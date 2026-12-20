/*
** A sandboxed Lua state for game rules. See wf_runtime.h for the contract.
**
** What makes it safe to replay on many devices:
** - a fixed string-hash seed (lua_all.c), so tables behave identically everywhere;
** - an instruction budget per load or call, counted by a hook that is reset at the start of every
**   call, so the point where a runaway script stops is the same on every device;
** - only the base, math, string, table and utf8 libraries; the Lua prelude removes the rest of
**   what game scripts must not touch (see prelude.lua).
** The memory cap is a safety net only: allocation sizes differ between 32- and 64-bit devices, so
** running out of memory is reported separately and never treated as a game outcome.
*/
#include "wf_runtime.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "lauxlib.h"
#include "lualib.h"
#include "lua.h"
#include "wf_codec.h"

/* Instructions between two hook calls. Small enough to stop promptly, large enough to be cheap. */
#define HOOK_INTERVAL 1000

/* Any constant works; it only has to be the same on every device (see lua_all.c). */
#define HASH_SEED 0x57AFA5Eu

struct WfRuntime {
  lua_State *L;
  size_t memory_used;
  size_t memory_limit;
  int out_of_memory;
  long long budget;
  long long spent;
  int budget_exhausted;
};

static WfRuntime *runtime_of(lua_State *L) {
  void *ud;
  lua_getallocf(L, &ud);
  return ud;
}

static void *counting_alloc(void *ud, void *ptr, size_t old_size, size_t new_size) {
  WfRuntime *rt = ud;
  if (ptr == NULL) old_size = 0; /* old_size then encodes the object type, not a size */
  if (new_size == 0) {
    free(ptr);
    rt->memory_used -= old_size;
    return NULL;
  }
  if (new_size > old_size && rt->memory_used + (new_size - old_size) > rt->memory_limit) {
    rt->out_of_memory = 1;
    return NULL;
  }
  void *block = realloc(ptr, new_size);
  if (block == NULL) {
    rt->out_of_memory = 1;
    return NULL;
  }
  rt->memory_used = rt->memory_used - old_size + new_size;
  return block;
}

static void count_hook(lua_State *L, lua_Debug *ar) {
  (void)ar;
  WfRuntime *rt = runtime_of(L);
  rt->spent += HOOK_INTERVAL;
  if (rt->spent > rt->budget) {
    rt->budget_exhausted = 1;
    /* From now on every single instruction raises again, so a pcall cannot swallow the error:
       the first instruction after it returns raises outside of it. */
    lua_sethook(L, count_hook, LUA_MASKCOUNT, 1);
    luaL_error(L, "instruction budget exhausted");
  }
}

static void start_metering(WfRuntime *rt, long long budget) {
  rt->budget = budget;
  rt->spent = 0;
  rt->budget_exhausted = 0;
  rt->out_of_memory = 0;
  /* lua_sethook resets the hook's instruction counter, which keeps counting deterministic. */
  lua_sethook(rt->L, count_hook, LUA_MASKCOUNT, HOOK_INTERVAL);
}

static WfResult make_result(int status, const void *data, size_t size) {
  WfResult result = {status, NULL, 0};
  if (size > 0) {
    result.data = malloc(size);
    if (result.data == NULL) {
      result.status = WF_OUT_OF_MEMORY;
      return result;
    }
    memcpy(result.data, data, size);
    result.size = size;
  }
  return result;
}

static WfResult error_result(WfRuntime *rt, int lua_status) {
  int status = WF_ERROR;
  if (rt->out_of_memory || lua_status == LUA_ERRMEM) {
    status = WF_OUT_OF_MEMORY;
  } else if (rt->budget_exhausted) {
    status = WF_BUDGET;
  }
  const char *message = lua_type(rt->L, -1) == LUA_TSTRING ? lua_tostring(rt->L, -1) : NULL;
  char fallback[64];
  if (message == NULL) {
    snprintf(fallback, sizeof fallback, "error object is a %s value", luaL_typename(rt->L, -1));
    message = fallback;
  }
  WfResult result = make_result(status, message, strlen(message));
  lua_settop(rt->L, 0);
  return result;
}

static int open_libraries(lua_State *L) {
  luaL_openselectedlibs(L, LUA_GLIBK | LUA_MATHLIBK | LUA_STRLIBK | LUA_TABLIBK | LUA_UTF8LIBK, 0);
  return 0;
}

WfRuntime *wf_create(size_t memory_limit) {
  WfRuntime *rt = calloc(1, sizeof *rt);
  if (rt == NULL) return NULL;
  rt->memory_limit = memory_limit;
  rt->L = lua_newstate(counting_alloc, rt, HASH_SEED);
  if (rt->L == NULL) {
    free(rt);
    return NULL;
  }
  start_metering(rt, 10 * 1000 * 1000);
  lua_pushcfunction(rt->L, open_libraries);
  if (lua_pcall(rt->L, 0, 0, 0) != LUA_OK) {
    wf_destroy(rt);
    return NULL;
  }
  return rt;
}

void wf_destroy(WfRuntime *rt) {
  if (rt == NULL) return;
  lua_close(rt->L);
  free(rt);
}

WfResult wf_load(WfRuntime *rt, const char *chunk_name, const char *source, size_t source_len,
                 long long instruction_budget) {
  lua_settop(rt->L, 0);
  start_metering(rt, instruction_budget);
  /* "t": text only. Precompiled bytecode can crash the VM and is never needed. */
  int status = luaL_loadbufferx(rt->L, source, source_len, chunk_name, "t");
  if (status == LUA_OK) status = lua_pcall(rt->L, 0, 0, 0);
  if (status != LUA_OK) return error_result(rt, status);
  lua_settop(rt->L, 0);
  return make_result(WF_OK, NULL, 0);
}

typedef struct {
  const char *function_name;
  const unsigned char *argument;
  size_t argument_len;
  WfBuffer output;
  char error[600];
} CallRequest;

/* Runs inside lua_pcall, because decoding, calling and encoding can all raise Lua errors. */
static int protected_call(lua_State *L) {
  CallRequest *request = lua_touserdata(L, 1);
  if (lua_getglobal(L, "__wayfare") != LUA_TTABLE) return luaL_error(L, "the prelude is not loaded");
  if (lua_getfield(L, -1, request->function_name) != LUA_TFUNCTION) {
    return luaL_error(L, "no host function named '%s'", request->function_name);
  }
  if (!wf_decode(L, request->argument, request->argument_len)) {
    return luaL_error(L, "malformed argument for '%s'", request->function_name);
  }
  lua_call(L, 1, 1);
  if (!wf_encode(L, -1, &request->output, request->error, sizeof request->error)) {
    return luaL_error(L, "'%s' returned a value that cannot be encoded: %s", request->function_name,
                      request->error);
  }
  return 0;
}

WfResult wf_call(WfRuntime *rt, const char *function_name, const unsigned char *argument,
                 size_t argument_len, long long instruction_budget) {
  CallRequest request = {function_name, argument, argument_len, {NULL, 0, 0}, {0}};
  lua_settop(rt->L, 0);
  start_metering(rt, instruction_budget);
  lua_pushcfunction(rt->L, protected_call);
  lua_pushlightuserdata(rt->L, &request);
  int status = lua_pcall(rt->L, 1, 0, 0);
  WfResult result;
  if (status == LUA_OK) {
    result = make_result(WF_OK, request.output.data, request.output.size);
    lua_settop(rt->L, 0);
  } else {
    result = error_result(rt, status);
  }
  wf_buffer_free(&request.output);
  return result;
}

void wf_free_result(WfResult *result) {
  free(result->data);
  result->data = NULL;
  result->size = 0;
}
