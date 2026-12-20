/*
** The whole native surface Wayfare needs from Lua: create a sandboxed state, run a chunk, call a
** host function by name with an encoded value, and get an encoded value back.
**
** Values cross the boundary in Wayfare's canonical encoding (see wf_codec.h and the Kotlin
** ValueCodec in :engine), never through the Lua stack API. That keeps the bindings for each
** platform (JNI on Android and the JVM, cinterop on iOS later) a few lines long and free of
** callbacks into the host.
*/
#ifndef WF_RUNTIME_H
#define WF_RUNTIME_H

#include <stddef.h>

typedef struct WfRuntime WfRuntime;

/* Outcome of a load or call. The numbers are part of the host bindings' contract. */
enum {
  WF_OK = 0,             /* data holds the encoded result */
  WF_ERROR = 1,          /* data holds a UTF-8 error message; deterministic on every device */
  WF_BUDGET = 2,         /* the instruction budget ran out; deterministic on every device */
  WF_OUT_OF_MEMORY = 3   /* the memory cap was hit; NOT deterministic across devices */
};

typedef struct {
  int status;
  unsigned char *data;
  size_t size;
} WfResult;

/* Creates a state with a fixed hash seed, a memory cap and the safe standard libraries. */
WfRuntime *wf_create(size_t memory_limit);

void wf_destroy(WfRuntime *rt);

/* Compiles text-only source and runs it with the global environment. */
WfResult wf_load(WfRuntime *rt, const char *chunk_name, const char *source, size_t source_len,
                 long long instruction_budget);

/* Calls the function `__wayfare[function_name]` with one decoded argument; encodes its result. */
WfResult wf_call(WfRuntime *rt, const char *function_name, const unsigned char *argument,
                 size_t argument_len, long long instruction_budget);

void wf_free_result(WfResult *result);

#endif
