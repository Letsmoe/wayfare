/*
** Lua 5.5.1 compiled as one translation unit (the layout of upstream's onelua.c, adapted from
** lua-kmp, MIT). Every platform compiles exactly this file, so every device runs the same
** interpreter build.
**
** Wayfare pins Lua's two sources of randomness here, through hooks Lua provides for it:
** - luai_makeseed seeds string hashing (and the unused math.random). A fixed value makes table
**   layout, and so iteration order, identical on every device.
** - l_randomizePivot lets table.sort pick random pivots on large unbalanced arrays. With equal
**   elements an unstable sort would then order them differently per device.
**
** It also removes the C locale from every result, because the host process's locale differs
** between Android, iOS and a desktop JVM:
** - l_strcoll: string comparison (`<`, table.sort) compares bytes instead of collating.
** - lua_getlocaledecpoint: numbers always use '.'.
** - the <ctype.h> classifiers used by string patterns and string.upper/lower: plain ASCII.
*/
#define luai_makeseed() 0x57AFA5Eu
#define l_randomizePivot(L) (~0u)
#define l_strcoll strcmp
#define lua_getlocaledecpoint() '.'

/* feature-test macros must be defined before any system header is seen */
#include "lprefix.h"

/* setup for luaconf.h */
#define LUA_CORE
#define LUA_LIB
#define ltable_c
#define lvm_c
#include "luaconf.h"

/* do not export internal symbols */
#undef LUAI_FUNC
#undef LUAI_DDEC
#undef LUAI_DDEF
#define LUAI_FUNC static
#define LUAI_DDEC(dec) /* empty */
#define LUAI_DDEF static

/* core */
#include "lzio.c"
#include "lctype.c"
#include "lopcodes.c"
#include "lmem.c"
#include "lundump.c"
#include "ldump.c"
#include "lstate.c"
/* lgc.c's static getmode() clashes with the BSD getmode() in Apple SDK headers. */
#define getmode wayfare_gc_getmode
#include "lgc.c"
#undef getmode
#include "llex.c"
#include "lcode.c"
#include "lparser.c"
#include "ldebug.c"
#include "lfunc.c"
#include "lobject.c"
#include "ltm.c"
#include "lstring.c"
#include "ltable.c"
#include "ldo.c"
#include "lvm.c"
#include "lapi.c"

/* ASCII-only character classes for the libraries below (see the header comment). */
#include <ctype.h>
static int wf_isupper(int c) { return c >= 'A' && c <= 'Z'; }
static int wf_islower(int c) { return c >= 'a' && c <= 'z'; }
static int wf_isalpha(int c) { return wf_isupper(c) || wf_islower(c); }
static int wf_isdigit(int c) { return c >= '0' && c <= '9'; }
static int wf_isalnum(int c) { return wf_isalpha(c) || wf_isdigit(c); }
static int wf_isxdigit(int c) { return wf_isdigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'); }
static int wf_isspace(int c) { return c == ' ' || (c >= '\t' && c <= '\r'); }
static int wf_iscntrl(int c) { return (c >= 0 && c < 32) || c == 127; }
static int wf_isgraph(int c) { return c > 32 && c < 127; }
static int wf_ispunct(int c) { return wf_isgraph(c) && !wf_isalnum(c); }
static int wf_toupper(int c) { return wf_islower(c) ? c - 'a' + 'A' : c; }
static int wf_tolower(int c) { return wf_isupper(c) ? c - 'A' + 'a' : c; }
#undef isupper
#undef islower
#undef isalpha
#undef isdigit
#undef isalnum
#undef isxdigit
#undef isspace
#undef iscntrl
#undef isgraph
#undef ispunct
#undef toupper
#undef tolower
#define isupper wf_isupper
#define islower wf_islower
#define isalpha wf_isalpha
#define isdigit wf_isdigit
#define isalnum wf_isalnum
#define isxdigit wf_isxdigit
#define isspace wf_isspace
#define iscntrl wf_iscntrl
#define isgraph wf_isgraph
#define ispunct wf_ispunct
#define toupper wf_toupper
#define tolower wf_tolower

/* auxiliary library */
#include "lauxlib.c"

/* standard libraries; only base, math, string, table and utf8 are ever opened (wf_runtime.c) */
#include "lbaselib.c"
#include "lcorolib.c"
#include "ldblib.c"
#include "liolib.c"
#include "lmathlib.c"
#include "loadlib.c"
#include "loslib.c"
#include "lstrlib.c"
#include "ltablib.c"
#include "lutf8lib.c"
#include "linit.c"
