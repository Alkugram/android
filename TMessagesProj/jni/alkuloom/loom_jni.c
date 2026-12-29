// JNI glue between loom-rs (loom.h) and org.alkugram.loom.LoomHost.
//
// Each frame is written into one little-endian byte buffer that Java reads through a direct ByteBuffer, so a page of a
// few hundred items costs one JNI call and not thousands. The layout of every record is mirrored in LoomFrame.java and
// LoomWire.java; change both together.
//
// The engine calls back only from inside a call that Java made on the view's thread, so the JNIEnv of that call is kept
// in the host for the callbacks. Java exceptions thrown by a callback are logged and cleared: nothing may unwind into
// the engine.

#include <jni.h>
#include <android/log.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "loom.h"

#define TAG "AlkuLoom"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// ---- Byte buffers ----

typedef struct Buf {
    uint8_t* data;
    size_t size, cap;
} Buf;

static void buf_put(Buf* b, const void* p, size_t n) {
    if (b->size + n > b->cap) {
        size_t cap = b->cap ? b->cap : 4096;
        while (cap < b->size + n) cap *= 2;
        uint8_t* grown = realloc(b->data, cap);
        if (!grown) abort();
        b->data = grown;
        b->cap = cap;
    }
    memcpy(b->data + b->size, p, n);
    b->size += n;
}
static void put_u8(Buf* b, uint8_t v) { buf_put(b, &v, 1); }
static void put_u32(Buf* b, uint32_t v) { buf_put(b, &v, 4); }
static void put_u64(Buf* b, uint64_t v) { buf_put(b, &v, 8); }
static void put_f64(Buf* b, double v) { buf_put(b, &v, 8); }
static void put_str(Buf* b, LoomString s) {
    put_u32(b, (uint32_t)s.size);
    if (s.size) buf_put(b, s.data, s.size);
}
static void put_rect(Buf* b, LoomRect r) {
    put_f64(b, r.x);
    put_f64(b, r.y);
    put_f64(b, r.width);
    put_f64(b, r.height);
}

// ---- Values: tag byte, then the payload. Mirrored in LoomWire.java. ----

enum { V_NONE, V_BOOL, V_INT, V_NUMBER, V_STRING, V_ITEMS, V_RECORD, V_LONG_LIST };

static void put_value(Buf* b, const LoomValue* v) {
    switch (v->kind) {
    case LOOM_VALUE_BOOL: put_u8(b, V_BOOL); put_u8(b, v->as.boolean); break;
    case LOOM_VALUE_INT: put_u8(b, V_INT); put_u64(b, (uint64_t)v->as.integer); break;
    case LOOM_VALUE_NUMBER: put_u8(b, V_NUMBER); put_f64(b, v->as.number); break;
    case LOOM_VALUE_STRING: put_u8(b, V_STRING); put_str(b, v->as.string); break;
    case LOOM_VALUE_ITEMS:
        put_u8(b, V_ITEMS);
        put_u32(b, (uint32_t)v->as.items.size);
        for (size_t i = 0; i < v->as.items.size; i++) put_value(b, &v->as.items.data[i]);
        break;
    case LOOM_VALUE_RECORD:
        put_u8(b, V_RECORD);
        put_u32(b, (uint32_t)v->as.record.size);
        for (size_t i = 0; i < v->as.record.size; i++) {
            put_str(b, v->as.record.data[i].name);
            put_value(b, &v->as.record.data[i].value);
        }
        break;
    case LOOM_VALUE_LONG_LIST:
        put_u8(b, V_LONG_LIST);
        put_u64(b, v->as.long_list.id);
        put_u64(b, v->as.long_list.size);
        break;
    default: put_u8(b, V_NONE); break;
    }
}

static void put_values(Buf* b, const LoomValue* v, size_t n) {
    put_u32(b, (uint32_t)n);
    for (size_t i = 0; i < n; i++) put_value(b, &v[i]);
}

// Decoded values live in an arena freed after the call that used them.
typedef struct Arena {
    void** blocks;
    size_t count, cap;
} Arena;

static void* arena_alloc(Arena* a, size_t n) {
    void* p = calloc(1, n ? n : 1);
    if (!p) abort();
    if (a->count == a->cap) {
        a->cap = a->cap ? a->cap * 2 : 16;
        a->blocks = realloc(a->blocks, a->cap * sizeof(void*));
        if (!a->blocks) abort();
    }
    a->blocks[a->count++] = p;
    return p;
}

static void arena_free(Arena* a) {
    for (size_t i = 0; i < a->count; i++) free(a->blocks[i]);
    free(a->blocks);
    a->blocks = NULL;
    a->count = a->cap = 0;
}

typedef struct Reader {
    const uint8_t* p;
    const uint8_t* end;
    bool bad;
} Reader;

static bool rd(Reader* r, void* out, size_t n) {
    if (r->bad || (size_t)(r->end - r->p) < n) {
        r->bad = true;
        memset(out, 0, n);
        return false;
    }
    memcpy(out, r->p, n);
    r->p += n;
    return true;
}
static uint8_t rd_u8(Reader* r) { uint8_t v; rd(r, &v, 1); return v; }
static uint32_t rd_u32(Reader* r) { uint32_t v; rd(r, &v, 4); return v; }
static uint64_t rd_u64(Reader* r) { uint64_t v; rd(r, &v, 8); return v; }
static double rd_f64(Reader* r) { double v; rd(r, &v, 8); return v; }
static LoomString rd_str(Reader* r, Arena* a) {
    uint32_t n = rd_u32(r);
    LoomString s = {"", 0};
    if (r->bad || (size_t)(r->end - r->p) < n) {
        r->bad = true;
        return s;
    }
    char* copy = arena_alloc(a, n + 1);
    memcpy(copy, r->p, n);
    r->p += n;
    s.data = copy;
    s.size = n;
    return s;
}

static void rd_value(Reader* r, Arena* a, LoomValue* v, int depth) {
    memset(v, 0, sizeof *v);
    if (depth > 64) {
        r->bad = true;
        return;
    }
    switch (rd_u8(r)) {
    case V_BOOL: v->kind = LOOM_VALUE_BOOL; v->as.boolean = rd_u8(r) != 0; break;
    case V_INT: v->kind = LOOM_VALUE_INT; v->as.integer = (int64_t)rd_u64(r); break;
    case V_NUMBER: v->kind = LOOM_VALUE_NUMBER; v->as.number = rd_f64(r); break;
    case V_STRING: v->kind = LOOM_VALUE_STRING; v->as.string = rd_str(r, a); break;
    case V_ITEMS: {
        uint32_t n = rd_u32(r);
        if (r->bad || n > (uint32_t)(r->end - r->p)) { r->bad = true; break; }
        LoomValue* items = arena_alloc(a, sizeof(LoomValue) * n);
        for (uint32_t i = 0; i < n && !r->bad; i++) rd_value(r, a, &items[i], depth + 1);
        v->kind = LOOM_VALUE_ITEMS;
        v->as.items.data = items;
        v->as.items.size = n;
        break;
    }
    case V_RECORD: {
        uint32_t n = rd_u32(r);
        if (r->bad || n > (uint32_t)(r->end - r->p)) { r->bad = true; break; }
        LoomField* fields = arena_alloc(a, sizeof(LoomField) * n);
        for (uint32_t i = 0; i < n && !r->bad; i++) {
            fields[i].name = rd_str(r, a);
            rd_value(r, a, &fields[i].value, depth + 1);
        }
        v->kind = LOOM_VALUE_RECORD;
        v->as.record.data = fields;
        v->as.record.size = n;
        break;
    }
    case V_LONG_LIST:
        v->kind = LOOM_VALUE_LONG_LIST;
        v->as.long_list.id = rd_u64(r);
        v->as.long_list.size = rd_u64(r);
        break;
    default: v->kind = LOOM_VALUE_NONE; break;
    }
}

// ---- The host ----

typedef struct Host {
    JNIEnv* env; // of the Java call that is running the engine now
    jobject peer; // global ref to the LoomHost
    LoomView* view;
    LoomApp app;
    LoomString* functions;
    size_t function_count;
    Buf frame;   // the last update, read by Java until the next one
    Buf events;  // the last batch of events
    Buf scratch; // one record handed to a callback
} Host;

static JavaVM* g_vm;
static jclass g_host_class;
static jmethodID m_measure_text, m_text_at, m_forget_text, m_measure, m_call, m_subscribe, m_unsubscribe, m_read_rows,
    m_string, m_format, m_wake, m_fault;

static bool catch_java(JNIEnv* env, const char* where) {
    if ((*env)->ExceptionCheck(env)) {
        LOGE("Java threw in %s", where);
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        return true;
    }
    return false;
}

// A direct ByteBuffer over a Buf; valid until the Buf changes.
static jobject wrap(JNIEnv* env, Buf* b) {
    static uint8_t empty;
    return (*env)->NewDirectByteBuffer(env, b->size ? b->data : &empty, (jlong)b->size);
}

// Java answers with a byte[] holding one encoded value, or null for none.
static void answer_bytes(JNIEnv* env, jbyteArray bytes, LoomAnswer* answer) {
    if (!bytes) return;
    jsize n = (*env)->GetArrayLength(env, bytes);
    jbyte* data = (*env)->GetByteArrayElements(env, bytes, NULL);
    Arena arena = {0};
    Reader r = {(const uint8_t*)data, (const uint8_t*)data + n, false};
    LoomValue value;
    rd_value(&r, &arena, &value, 0);
    if (!r.bad) loom_answer(answer, &value);
    else LOGE("bad value from Java");
    arena_free(&arena);
    (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
    (*env)->DeleteLocalRef(env, bytes);
}

static void put_font(Buf* b, const LoomFont* f) {
    put_str(b, f->family);
    put_f64(b, f->size);
    put_u32(b, f->weight);
    put_u32(b, f->flags);
}

static void put_text(Buf* b, const LoomText* t) {
    put_u64(b, t->layout);
    put_f64(b, t->max_width);
    put_u32(b, t->align);
    put_u32(b, t->truncation);
    put_u32(b, t->max_lines);
    put_f64(b, t->line_height);
    put_rect(b, t->bounds);
    put_u8(b, t->right_to_left);
    put_u32(b, (uint32_t)t->run_count);
    for (size_t i = 0; i < t->run_count; i++) {
        const LoomRun* run = &t->runs[i];
        put_str(b, run->text);
        put_str(b, run->image);
        put_f64(b, run->image_size.x);
        put_f64(b, run->image_size.y);
        put_font(b, &run->font);
        put_u32(b, run->color);
        put_u32(b, run->flags);
    }
}

static void put_image(Buf* b, const LoomImage* i) {
    put_str(b, i->name);
    put_u32(b, i->fit);
    put_u32(b, i->tint);
    put_rect(b, i->bounds);
}

static void put_control(Buf* b, const LoomControl* c) {
    put_u32(b, c->kind);
    put_str(b, c->look);
    put_f64(b, c->value);
    put_u8(b, c->mixed);
    put_f64(b, c->min);
    put_f64(b, c->max);
    put_f64(b, c->step);
    put_f64(b, c->ticks);
    put_u32(b, (uint32_t)c->title_count);
    for (size_t i = 0; i < c->title_count; i++) put_str(b, c->titles[i]);
    put_u32(b, c->tint);
    put_rect(b, c->bounds);
}

static void put_field(Buf* b, const LoomFieldItem* f) {
    put_str(b, f->text);
    put_str(b, f->placeholder);
    put_str(b, f->look);
    put_font(b, &f->font);
    put_u32(b, f->color);
    put_u32(b, f->max_lines);
    put_u32(b, f->max_length);
    put_u8(b, f->secret);
    put_rect(b, f->bounds);
}

static void put_content(Buf* b, const LoomContent* c) {
    put_str(b, c->name);
    put_u32(b, c->tint);
    put_rect(b, c->bounds);
}

static void put_stops(Buf* b, const LoomStop* stops, size_t n) {
    put_u32(b, (uint32_t)n);
    for (size_t i = 0; i < n; i++) {
        put_f64(b, stops[i].at);
        put_u32(b, stops[i].color);
    }
}

static void put_style(Buf* b, const LoomStyle* s) {
    put_u8(b, s != NULL);
    if (!s) return;
    put_f64(b, s->opacity);
    put_f64(b, s->fade);
    put_f64(b, s->anchor.x);
    put_f64(b, s->anchor.y);
    put_f64(b, s->offset.x);
    put_f64(b, s->offset.y);
    put_f64(b, s->shift.x);
    put_f64(b, s->shift.y);
    put_f64(b, s->scale.x);
    put_f64(b, s->scale.y);
    put_f64(b, s->grow.x);
    put_f64(b, s->grow.y);
    put_f64(b, s->rotation);
    put_u32(b, s->background);
    for (int i = 0; i < 4; i++) put_f64(b, s->corners[i]);
    put_u8(b, s->clips);
    put_u8(b, s->mirrored);
    put_str(b, s->material);
    put_f64(b, s->blur);
    put_u8(b, s->gradient != NULL);
    if (s->gradient) {
        put_u32(b, s->gradient->kind);
        put_f64(b, s->gradient->start.x);
        put_f64(b, s->gradient->start.y);
        put_f64(b, s->gradient->end.x);
        put_f64(b, s->gradient->end.y);
        put_stops(b, s->gradient->stops, s->gradient->stop_count);
    }
    put_u8(b, s->border != NULL);
    if (s->border) {
        put_u32(b, s->border->color);
        put_f64(b, s->border->left);
        put_f64(b, s->border->top);
        put_f64(b, s->border->right);
        put_f64(b, s->border->bottom);
        put_f64(b, s->border->dash);
        put_f64(b, s->border->gap);
        put_f64(b, s->border->dash_start);
    }
    put_u8(b, s->shadow != NULL);
    if (s->shadow) {
        put_u32(b, s->shadow->color);
        put_f64(b, s->shadow->opacity);
        put_f64(b, s->shadow->radius);
        put_f64(b, s->shadow->x);
        put_f64(b, s->shadow->y);
    }
}

static void put_item(Buf* b, const LoomItem* it) {
    put_u64(b, it->id);
    put_u32(b, it->parent);
    put_u32(b, it->end);
    put_u32(b, it->kind);
    put_u32(b, it->flags);
    put_rect(b, it->frame);
    put_str(b, it->name);
    put_style(b, it->style);
    put_u8(b, it->sticky != NULL);
    if (it->sticky) {
        put_u64(b, it->sticky->scroll);
        put_f64(b, it->sticky->inset);
        put_f64(b, it->sticky->limit);
    }
    put_u8(b, it->lift != NULL);
    if (it->lift) {
        put_u64(b, it->lift->scroll);
        put_f64(b, it->lift->at.x);
        put_f64(b, it->lift->at.y);
    }
    put_u32(b, (uint32_t)it->animation_count);
    for (size_t i = 0; i < it->animation_count; i++) {
        const LoomAnimation* a = &it->animations[i];
        put_u32(b, a->property);
        put_u8(b, a->components);
        put_u8(b, a->reverses);
        put_f64(b, a->start);
        put_f64(b, a->duration);
        put_f64(b, a->times);
        put_u32(b, (uint32_t)a->key_count);
        for (size_t k = 0; k < a->key_count; k++) {
            const LoomKeyFrame* key = &a->keys[k];
            put_f64(b, key->at);
            for (int c = 0; c < 4; c++) put_f64(b, key->value[c]);
            put_u32(b, key->curve.kind);
            for (int c = 0; c < 4; c++) put_f64(b, key->curve.values[c]);
        }
    }
    switch (it->kind) {
    case LOOM_ITEM_TEXT: put_text(b, it->as.text); break;
    case LOOM_ITEM_IMAGE: put_image(b, it->as.image); break;
    case LOOM_ITEM_PATH: {
        const LoomPath* p = it->as.path;
        put_u32(b, (uint32_t)p->step_count);
        if (p->step_count) buf_put(b, p->steps, p->step_count);
        put_u32(b, (uint32_t)p->point_count);
        for (size_t i = 0; i < p->point_count; i++) {
            put_f64(b, p->points[i].x);
            put_f64(b, p->points[i].y);
        }
        put_u8(b, p->even_odd);
        put_u32(b, p->fill);
        put_u32(b, p->line);
        put_f64(b, p->line_width);
        put_u32(b, p->line_end);
        put_u32(b, p->line_join);
        put_f64(b, p->line_from);
        put_f64(b, p->line_to);
        break;
    }
    case LOOM_ITEM_CONTROL: put_control(b, it->as.control); break;
    case LOOM_ITEM_FIELD: put_field(b, it->as.field); break;
    case LOOM_ITEM_CONTENT: put_content(b, it->as.content); break;
    case LOOM_ITEM_SCROLL: {
        const LoomScroll* s = it->as.scroll;
        put_u32(b, s->flags);
        put_f64(b, s->min);
        put_f64(b, s->max);
        put_f64(b, s->ready_from);
        put_f64(b, s->ready_to);
        put_str(b, s->look);
        break;
    }
    default: break;
    }
}

// ---- Callbacks from the engine ----

static void cb_measure_text(void* context, const LoomText* text, LoomTextSize* size) {
    Host* h = context;
    JNIEnv* env = h->env;
    memset(size, 0, sizeof *size);
    h->scratch.size = 0;
    put_text(&h->scratch, text);
    jobject buf = wrap(env, &h->scratch);
    jdoubleArray out = (*env)->CallObjectMethod(env, h->peer, m_measure_text, buf);
    (*env)->DeleteLocalRef(env, buf);
    if (catch_java(env, "measureText") || !out) return;
    jdouble v[5] = {0};
    (*env)->GetDoubleArrayRegion(env, out, 0, 5, v);
    (*env)->DeleteLocalRef(env, out);
    size->width = v[0];
    size->height = v[1];
    size->baseline = v[2];
    size->last_baseline = v[3];
    size->lines = (uint32_t)v[4];
}

static uint32_t cb_text_at(void* context, const LoomText* text, LoomPoint size, LoomPoint point) {
    Host* h = context;
    JNIEnv* env = h->env;
    h->scratch.size = 0;
    put_text(&h->scratch, text);
    jobject buf = wrap(env, &h->scratch);
    jint run = (*env)->CallIntMethod(env, h->peer, m_text_at, buf, size.x, size.y, point.x, point.y);
    (*env)->DeleteLocalRef(env, buf);
    if (catch_java(env, "textAt") || run < 0) return LOOM_NO_INDEX;
    return (uint32_t)run;
}

static void cb_forget_text(void* context, uint64_t layout) {
    Host* h = context;
    JNIEnv* env = h->env;
    if (!env) return;
    (*env)->CallVoidMethod(env, h->peer, m_forget_text, (jlong)layout);
    catch_java(env, "forgetText");
}

static bool cb_measure(void* context, const LoomMeasure* what, LoomPoint* size) {
    Host* h = context;
    JNIEnv* env = h->env;
    h->scratch.size = 0;
    put_u32(&h->scratch, what->kind);
    put_f64(&h->scratch, what->max_width);
    put_f64(&h->scratch, what->max_height);
    switch (what->kind) {
    case LOOM_ITEM_IMAGE: put_image(&h->scratch, what->as.image); break;
    case LOOM_ITEM_CONTROL: put_control(&h->scratch, what->as.control); break;
    case LOOM_ITEM_FIELD: put_field(&h->scratch, what->as.field); break;
    case LOOM_ITEM_CONTENT: put_content(&h->scratch, what->as.content); break;
    default: return false;
    }
    jobject buf = wrap(env, &h->scratch);
    jdoubleArray out = (*env)->CallObjectMethod(env, h->peer, m_measure, buf);
    (*env)->DeleteLocalRef(env, buf);
    if (catch_java(env, "measure") || !out) return false;
    jdouble v[2] = {0};
    (*env)->GetDoubleArrayRegion(env, out, 0, 2, v);
    (*env)->DeleteLocalRef(env, out);
    size->x = v[0];
    size->y = v[1];
    return true;
}

static jobject wrap_values(Host* h, const LoomValue* arguments, size_t count) {
    h->scratch.size = 0;
    put_values(&h->scratch, arguments, count);
    return wrap(h->env, &h->scratch);
}

static void cb_call(void* context, uint32_t function, const LoomValue* arguments, size_t count, LoomAnswer* answer) {
    Host* h = context;
    JNIEnv* env = h->env;
    jobject buf = wrap_values(h, arguments, count);
    jbyteArray out = (*env)->CallObjectMethod(env, h->peer, m_call, (jint)function, buf);
    (*env)->DeleteLocalRef(env, buf);
    if (catch_java(env, "call")) return;
    answer_bytes(env, out, answer);
}

static void cb_subscribe(void* context, uint64_t subscription, uint32_t function, const LoomValue* arguments,
                         size_t count, LoomAnswer* answer) {
    Host* h = context;
    JNIEnv* env = h->env;
    jobject buf = wrap_values(h, arguments, count);
    jbyteArray out = (*env)->CallObjectMethod(env, h->peer, m_subscribe, (jlong)subscription, (jint)function, buf);
    (*env)->DeleteLocalRef(env, buf);
    if (catch_java(env, "subscribe")) return;
    answer_bytes(env, out, answer);
}

static void cb_unsubscribe(void* context, uint64_t subscription) {
    Host* h = context;
    JNIEnv* env = h->env;
    if (!env) return;
    (*env)->CallVoidMethod(env, h->peer, m_unsubscribe, (jlong)subscription);
    catch_java(env, "unsubscribe");
}

static void cb_read_rows(void* context, uint64_t list, uint64_t first, uint64_t count, LoomAnswer* answer) {
    Host* h = context;
    JNIEnv* env = h->env;
    jbyteArray out = (*env)->CallObjectMethod(env, h->peer, m_read_rows, (jlong)list, (jlong)first, (jlong)count);
    if (catch_java(env, "readRows")) return;
    answer_bytes(env, out, answer);
}

static jbyteArray bytes_of(JNIEnv* env, LoomString s) {
    jbyteArray out = (*env)->NewByteArray(env, (jsize)s.size);
    if (out && s.size) (*env)->SetByteArrayRegion(env, out, 0, (jsize)s.size, (const jbyte*)s.data);
    return out;
}

static void cb_string(void* context, LoomString key, const LoomValue* arguments, size_t count, LoomAnswer* answer) {
    Host* h = context;
    JNIEnv* env = h->env;
    jbyteArray name = bytes_of(env, key);
    jobject buf = wrap_values(h, arguments, count);
    jbyteArray out = (*env)->CallObjectMethod(env, h->peer, m_string, name, buf);
    (*env)->DeleteLocalRef(env, buf);
    (*env)->DeleteLocalRef(env, name);
    if (catch_java(env, "string")) return;
    answer_bytes(env, out, answer);
}

static void cb_format(void* context, LoomFormat format, const LoomValue* arguments, size_t count, LoomAnswer* answer) {
    Host* h = context;
    JNIEnv* env = h->env;
    jobject buf = wrap_values(h, arguments, count);
    jbyteArray out = (*env)->CallObjectMethod(env, h->peer, m_format, (jint)format, buf);
    (*env)->DeleteLocalRef(env, buf);
    if (catch_java(env, "format")) return;
    answer_bytes(env, out, answer);
}

static void cb_wake(void* context) {
    Host* h = context;
    JNIEnv* env = h->env;
    if (!env) return;
    (*env)->CallVoidMethod(env, h->peer, m_wake);
    catch_java(env, "wake");
}

// Where a page went wrong. The details can hold one of the page's numbers, so they stay here.
static void cb_fault(void* context, const LoomFault* fault) {
    Host* h = context;
    JNIEnv* env = h->env;
    if (!env) return;
    jbyteArray file = bytes_of(env, fault->at.file);
    jbyteArray component = bytes_of(env, fault->component);
    jbyteArray message = bytes_of(env, fault->message);
    if (file && component && message)
        (*env)->CallVoidMethod(env, h->peer, m_fault, file, (jint)fault->at.line, component, message);
    catch_java(env, "fault");
    if (file) (*env)->DeleteLocalRef(env, file);
    if (component) (*env)->DeleteLocalRef(env, component);
    if (message) (*env)->DeleteLocalRef(env, message);
}

// ---- Helpers for natives ----

static LoomString utf8_of(JNIEnv* env, jbyteArray bytes, Arena* a) {
    LoomString s = {"", 0};
    if (!bytes) return s;
    jsize n = (*env)->GetArrayLength(env, bytes);
    char* copy = arena_alloc(a, (size_t)n + 1);
    (*env)->GetByteArrayRegion(env, bytes, 0, n, (jbyte*)copy);
    s.data = copy;
    s.size = (size_t)n;
    return s;
}

// A byte[] holding one encoded value.
static bool value_of(JNIEnv* env, jbyteArray bytes, Arena* a, LoomValue* value) {
    memset(value, 0, sizeof *value);
    if (!bytes) return true;
    LoomString raw = utf8_of(env, bytes, a);
    Reader r = {(const uint8_t*)raw.data, (const uint8_t*)raw.data + raw.size, false};
    rd_value(&r, a, value, 0);
    return !r.bad;
}

// A byte[] holding a count and that many values.
static bool values_of(JNIEnv* env, jbyteArray bytes, Arena* a, LoomValue** values, size_t* count) {
    *values = NULL;
    *count = 0;
    if (!bytes) return true;
    LoomString raw = utf8_of(env, bytes, a);
    Reader r = {(const uint8_t*)raw.data, (const uint8_t*)raw.data + raw.size, false};
    uint32_t n = rd_u32(&r);
    if (r.bad || n > raw.size) return false;
    LoomValue* list = arena_alloc(a, sizeof(LoomValue) * n);
    for (uint32_t i = 0; i < n && !r.bad; i++) rd_value(&r, a, &list[i], 0);
    *values = list;
    *count = n;
    return !r.bad;
}

static Host* host_of(JNIEnv* env, jlong handle) {
    Host* h = (Host*)(intptr_t)handle;
    if (h) h->env = env;
    return h;
}

static void done_with(Host* h) {
    if (h) h->env = NULL;
}

// ---- Natives ----

// UTF-8 bytes: NewStringUTF takes another encoding, and stops a debug app at an emoji.
static jbyteArray n_error(JNIEnv* env, jclass cls) {
    (void)cls;
    return bytes_of(env, loom_error());
}

static jlong n_load_page(JNIEnv* env, jclass cls, jbyteArray data) {
    (void)cls;
    Arena a = {0};
    LoomString bytes = utf8_of(env, data, &a);
    LoomPage* page = NULL;
    LoomStatus status = loom_page_load(bytes.data, bytes.size, &page);
    arena_free(&a);
    return status == LOOM_OK ? (jlong)(intptr_t)page : 0;
}

#ifdef ALKULOOM_COMPILER
typedef struct Modules {
    JNIEnv* env;
    jobjectArray names; // module paths, as byte[]
    jobjectArray texts;
    Arena* arena;
} Modules;

static bool give_module(void* context, LoomString path, LoomString from, LoomModule* module) {
    (void)from;
    Modules* m = context;
    JNIEnv* env = m->env;
    if (!m->names) return false;
    jsize n = (*env)->GetArrayLength(env, m->names);
    for (jsize i = 0; i < n; i++) {
        jbyteArray name = (*env)->GetObjectArrayElement(env, m->names, i);
        LoomString s = utf8_of(env, name, m->arena);
        (*env)->DeleteLocalRef(env, name);
        if (s.size == path.size && memcmp(s.data, path.data, s.size) == 0) {
            jbyteArray text = (*env)->GetObjectArrayElement(env, m->texts, i);
            module->id = path;
            module->text = utf8_of(env, text, m->arena);
            (*env)->DeleteLocalRef(env, text);
            return true;
        }
    }
    return false;
}
#endif

static jlong n_compile(JNIEnv* env, jclass cls, jbyteArray source, jbyteArray name, jbyteArray prelude,
                       jobjectArray libraries, jobjectArray module_names, jobjectArray module_texts) {
    (void)cls;
#ifdef ALKULOOM_COMPILER
    Arena a = {0};
    LoomCompile compile = {0};
    compile.source = utf8_of(env, source, &a);
    compile.name = utf8_of(env, name, &a);
    compile.prelude = utf8_of(env, prelude, &a);
    jsize count = libraries ? (*env)->GetArrayLength(env, libraries) : 0;
    LoomString* libs = arena_alloc(&a, sizeof(LoomString) * (size_t)(count ? count : 1));
    for (jsize i = 0; i < count; i++) {
        jbyteArray lib = (*env)->GetObjectArrayElement(env, libraries, i);
        libs[i] = utf8_of(env, lib, &a);
        (*env)->DeleteLocalRef(env, lib);
    }
    compile.libraries = libs;
    compile.library_count = (size_t)count;
    Modules modules = {env, module_names, module_texts, &a};
    compile.context = &modules;
    compile.module = give_module;
    LoomPage* page = NULL;
    LoomStatus status = loom_page_compile(&compile, &page);
    arena_free(&a);
    return status == LOOM_OK ? (jlong)(intptr_t)page : 0;
#else
    (void)env; (void)source; (void)name; (void)prelude; (void)libraries; (void)module_names; (void)module_texts;
    return 0;
#endif
}

static jboolean n_has_compiler(JNIEnv* env, jclass cls) {
    (void)env; (void)cls;
#ifdef ALKULOOM_COMPILER
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

static void n_free_page(JNIEnv* env, jclass cls, jlong page) {
    (void)env; (void)cls;
    if (page) loom_page_free((LoomPage*)(intptr_t)page);
}

static jlong n_create(JNIEnv* env, jobject thiz, jlong page, jobjectArray functions) {
    Host* h = calloc(1, sizeof(Host));
    if (!h) return 0;
    h->env = env;
    h->peer = (*env)->NewGlobalRef(env, thiz);
    h->function_count = functions ? (size_t)(*env)->GetArrayLength(env, functions) : 0;
    h->functions = calloc(h->function_count ? h->function_count : 1, sizeof(LoomString));
    for (size_t i = 0; i < h->function_count; i++) {
        jbyteArray f = (*env)->GetObjectArrayElement(env, functions, (jsize)i);
        jsize n = (*env)->GetArrayLength(env, f);
        char* copy = malloc((size_t)n + 1);
        (*env)->GetByteArrayRegion(env, f, 0, n, (jbyte*)copy);
        h->functions[i].data = copy;
        h->functions[i].size = (size_t)n;
        (*env)->DeleteLocalRef(env, f);
    }
    h->app.context = h;
    h->app.measure_text = cb_measure_text;
    h->app.text_at = cb_text_at;
    h->app.forget_text = cb_forget_text;
    h->app.measure = cb_measure;
    h->app.call = cb_call;
    h->app.subscribe = cb_subscribe;
    h->app.unsubscribe = cb_unsubscribe;
    h->app.read_rows = cb_read_rows;
    h->app.string = cb_string;
    h->app.format = cb_format;
    h->app.wake = cb_wake;
    h->app.fault = cb_fault;
    // row_with_key stays NULL: no list of ours is asked for a row by its key, and without it the engine looks itself.
    h->app.functions = h->functions;
    h->app.function_count = h->function_count;
    if (loom_view_create(LOOM_INTERFACE, (LoomPage*)(intptr_t)page, &h->app, &h->view) != LOOM_OK) {
        (*env)->DeleteGlobalRef(env, h->peer);
        for (size_t i = 0; i < h->function_count; i++) free((void*)h->functions[i].data);
        free(h->functions);
        free(h);
        return 0;
    }
    done_with(h);
    return (jlong)(intptr_t)h;
}

static void n_free(JNIEnv* env, jclass cls, jlong handle) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return;
    loom_view_free(h->view);
    (*env)->DeleteGlobalRef(env, h->peer);
    for (size_t i = 0; i < h->function_count; i++) free((void*)h->functions[i].data);
    free(h->functions);
    free(h->frame.data);
    free(h->events.data);
    free(h->scratch.data);
    free(h);
}

static jint n_theme(JNIEnv* env, jclass cls, jlong handle, jobjectArray color_names, jintArray colors,
                    jobjectArray font_names, jdoubleArray font_sizes, jintArray font_weights, jdoubleArray line_heights,
                    jboolean dark, jboolean rtl, jboolean less_motion, jdouble hold_time, jdouble drag_distance) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    jsize nc = (*env)->GetArrayLength(env, colors);
    LoomNamedColor* named = arena_alloc(&a, sizeof(LoomNamedColor) * (size_t)(nc ? nc : 1));
    jint* cv = (*env)->GetIntArrayElements(env, colors, NULL);
    for (jsize i = 0; i < nc; i++) {
        jbyteArray name = (*env)->GetObjectArrayElement(env, color_names, i);
        named[i].name = utf8_of(env, name, &a);
        named[i].color = (LoomColor)cv[i];
        (*env)->DeleteLocalRef(env, name);
    }
    (*env)->ReleaseIntArrayElements(env, colors, cv, JNI_ABORT);
    jsize nf = font_names ? (*env)->GetArrayLength(env, font_names) : 0;
    LoomNamedFont* fonts = arena_alloc(&a, sizeof(LoomNamedFont) * (size_t)(nf ? nf : 1));
    if (nf) {
        jdouble* sizes = (*env)->GetDoubleArrayElements(env, font_sizes, NULL);
        jint* weights = (*env)->GetIntArrayElements(env, font_weights, NULL);
        jdouble* lines = (*env)->GetDoubleArrayElements(env, line_heights, NULL);
        for (jsize i = 0; i < nf; i++) {
            jbyteArray name = (*env)->GetObjectArrayElement(env, font_names, i);
            fonts[i].name = utf8_of(env, name, &a);
            fonts[i].font.size = sizes[i];
            fonts[i].font.weight = (uint32_t)weights[i];
            fonts[i].line_height = lines[i];
            (*env)->DeleteLocalRef(env, name);
        }
        (*env)->ReleaseDoubleArrayElements(env, font_sizes, sizes, JNI_ABORT);
        (*env)->ReleaseIntArrayElements(env, font_weights, weights, JNI_ABORT);
        (*env)->ReleaseDoubleArrayElements(env, line_heights, lines, JNI_ABORT);
    }
    LoomTheme theme = {0};
    theme.colors = named;
    theme.color_count = (size_t)nc;
    theme.fonts = fonts;
    theme.font_count = (size_t)nf;
    theme.dark = dark;
    theme.right_to_left = rtl;
    theme.less_motion = less_motion;
    theme.hold_time = hold_time;
    theme.drag_distance = drag_distance;
    theme.hover_keeps_press = true;
    LoomStatus status = loom_view_theme(h->view, &theme);
    arena_free(&a);
    done_with(h);
    return (jint)status;
}

static jint n_resize(JNIEnv* env, jclass cls, jlong handle, jdouble width, jdouble height, jdouble scale) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    LoomStatus status = loom_view_resize(h->view, width, height, scale);
    done_with(h);
    return (jint)status;
}

static void put_items(Buf* b, const LoomUpdate* u, bool full) {
    bool whole = full || u->removed_count > 0;
    for (size_t i = 0; i < u->change_count && !whole; i++)
        whole = (u->changes[i].what & (LOOM_CHANGE_ADDED | LOOM_CHANGE_CHILDREN)) != 0;
    put_u8(b, whole);
    put_u32(b, (uint32_t)u->item_count);
    if (!whole) {
        put_u32(b, (uint32_t)u->change_count);
        for (size_t i = 0; i < u->change_count; i++) {
            put_u32(b, u->changes[i].index);
            put_item(b, &u->items[u->changes[i].index]);
        }
        return;
    }
    size_t next = 0; // `changes` are in the order of `items`
    for (size_t i = 0; i < u->item_count; i++) {
        const LoomItem* it = &u->items[i];
        bool changed = next < u->change_count && u->changes[next].index == i;
        next += changed;
        put_u8(b, full || changed);
        if (full || changed) {
            put_item(b, it);
        } else {
            put_u64(b, it->id);
            put_u32(b, it->parent);
            put_u32(b, it->end);
        }
    }
}

// The items that changed since the last update, or all of them with `full`, then next, moving_until, focused,
// keeps_pointer and kept_pointer. LoomFrame.update keeps the others. When it is null, `out` has the status, and
// nativeError says why.
static jobject n_update(JNIEnv* env, jclass cls, jlong handle, jdouble now, jdouble utc, jboolean full, jintArray out) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return NULL;
    const LoomUpdate* u = NULL;
    jint status = (jint)loom_view_update(h->view, now, utc, &u);
    (*env)->SetIntArrayRegion(env, out, 0, 1, &status);
    jobject result = NULL;
    if (status == LOOM_OK && u) {
        Buf* b = &h->frame;
        b->size = 0;
        put_items(b, u, full);
        put_f64(b, u->next);
        put_f64(b, u->moving_until);
        put_u64(b, u->focused);
        put_u8(b, u->keeps_pointer);
        put_u32(b, u->kept_pointer);
        result = wrap(env, b);
    }
    done_with(h);
    return result;
}

// Every waiting event, or null for none: count, then kind, function, call, name, arguments, item, to, duration, curve,
// until.
static jobject n_events(JNIEnv* env, jclass cls, jlong handle) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return NULL;
    Buf* b = &h->events;
    b->size = 0;
    put_u32(b, 0);
    uint32_t count = 0;
    const LoomEvent* e;
    while ((e = loom_view_next_event(h->view)) != NULL) {
        put_u32(b, e->kind);
        put_u32(b, e->function);
        put_u64(b, e->call);
        put_str(b, e->name);
        put_values(b, e->arguments, e->argument_count);
        put_u64(b, e->item);
        put_f64(b, e->to);
        put_f64(b, e->duration);
        put_u32(b, e->curve.kind);
        for (int c = 0; c < 4; c++) put_f64(b, e->curve.values[c]);
        put_f64(b, e->until);
        count++;
    }
    memcpy(b->data, &count, 4);
    jobject result = count ? wrap(env, b) : NULL;
    done_with(h);
    return result;
}

static jint n_set(JNIEnv* env, jclass cls, jlong handle, jdouble now, jbyteArray name, jbyteArray value) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    LoomValue v;
    LoomStatus status = LOOM_BAD_CALL;
    if (value_of(env, value, &a, &v)) status = loom_view_set(h->view, now, utf8_of(env, name, &a), &v);
    arena_free(&a);
    done_with(h);
    return (jint)status;
}

static jint n_send(JNIEnv* env, jclass cls, jlong handle, jdouble now, jbyteArray name, jbyteArray arguments) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    LoomValue* values;
    size_t count;
    LoomStatus status = LOOM_BAD_CALL;
    if (values_of(env, arguments, &a, &values, &count))
        status = loom_view_send(h->view, now, utf8_of(env, name, &a), values, count);
    arena_free(&a);
    done_with(h);
    return (jint)status;
}

static jint n_answer(JNIEnv* env, jclass cls, jlong handle, jdouble now, jlong call, jbyteArray value,
                     jboolean failed) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    LoomValue v;
    LoomStatus status = LOOM_BAD_CALL;
    if (value_of(env, value, &a, &v)) status = loom_view_answer(h->view, now, (uint64_t)call, &v, failed);
    arena_free(&a);
    done_with(h);
    return (jint)status;
}

static jint n_deliver(JNIEnv* env, jclass cls, jlong handle, jdouble now, jlong subscription, jbyteArray value) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    LoomValue v;
    LoomStatus status = LOOM_BAD_CALL;
    if (value_of(env, value, &a, &v)) status = loom_view_deliver(h->view, now, (uint64_t)subscription, &v);
    arena_free(&a);
    done_with(h);
    return (jint)status;
}

static jint n_watch(JNIEnv* env, jclass cls, jlong handle, jobjectArray names) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    jsize n = names ? (*env)->GetArrayLength(env, names) : 0;
    LoomString* list = arena_alloc(&a, sizeof(LoomString) * (size_t)(n ? n : 1));
    for (jsize i = 0; i < n; i++) {
        jbyteArray s = (*env)->GetObjectArrayElement(env, names, i);
        list[i] = utf8_of(env, s, &a);
        (*env)->DeleteLocalRef(env, s);
    }
    LoomStatus status = loom_view_watch(h->view, list, (size_t)n);
    arena_free(&a);
    done_with(h);
    return (jint)status;
}

static jint n_rows_changed(JNIEnv* env, jclass cls, jlong handle, jdouble now, jlong list, jlongArray changes) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    jsize n = (*env)->GetArrayLength(env, changes) / 3;
    jlong* raw = (*env)->GetLongArrayElements(env, changes, NULL);
    LoomRowChange* rows = calloc((size_t)(n ? n : 1), sizeof(LoomRowChange));
    for (jsize i = 0; i < n; i++) {
        rows[i].first = (uint64_t)raw[i * 3];
        rows[i].removed = (uint64_t)raw[i * 3 + 1];
        rows[i].added = (uint64_t)raw[i * 3 + 2];
    }
    (*env)->ReleaseLongArrayElements(env, changes, raw, JNI_ABORT);
    LoomStatus status = loom_view_rows_changed(h->view, now, (uint64_t)list, rows, (size_t)n);
    free(rows);
    done_with(h);
    return (jint)status;
}

// out: flags, item, scroll, cursor. Returns the status.
static jint n_pointer(JNIEnv* env, jclass cls, jlong handle, jint action, jint kind, jint id, jint button,
                      jdouble x, jdouble y, jdouble time, jboolean taken, jlongArray out) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    LoomPointer p = {0};
    p.action = (LoomPointerAction)action;
    p.kind = (LoomPointerKind)kind;
    p.id = (uint32_t)id;
    p.button = (LoomButton)button;
    p.clicks = 1;
    p.position.x = x;
    p.position.y = y;
    p.time = time;
    p.taken = taken;
    LoomPointerResult result = {0};
    LoomStatus status = loom_view_pointer(h->view, &p, &result);
    jlong v[4] = {(jlong)result.flags, (jlong)result.item, (jlong)result.scroll, (jlong)result.cursor};
    (*env)->SetLongArrayRegion(env, out, 0, 4, v);
    done_with(h);
    return (jint)status;
}

static jint n_key(JNIEnv* env, jclass cls, jlong handle, jbyteArray name, jint modifiers, jlong field, jboolean down,
                  jboolean repeats, jdouble time) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    LoomKey key = {0};
    key.name = utf8_of(env, name, &a);
    key.modifiers = (LoomModifiers)modifiers;
    key.field = (LoomId)field;
    key.down = down;
    key.repeats = repeats;
    key.time = time;
    LoomKeyResult result = LOOM_KEY_UNUSED;
    LoomStatus status = loom_view_key(h->view, &key, &result);
    arena_free(&a);
    done_with(h);
    return status == LOOM_OK ? (jint)result : -1 - (jint)status;
}

static jlong n_focus(JNIEnv* env, jclass cls, jlong handle, jdouble now, jint focus, jlong item) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return 0;
    LoomId focused = 0;
    loom_view_focus(h->view, now, (LoomFocus)focus, (LoomId)item, LOOM_NO_INDEX, &focused);
    done_with(h);
    return (jlong)focused;
}

static jint n_scrolled(JNIEnv* env, jclass cls, jlong handle, jdouble now, jlong scroll, jdouble at, jdouble rest) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    LoomStatus status = loom_view_scrolled(h->view, now, (LoomId)scroll, at, rest);
    done_with(h);
    return (jint)status;
}

static jint n_changed(JNIEnv* env, jclass cls, jlong handle, jdouble now, jlong item, jbyteArray value,
                      jboolean done) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    Arena a = {0};
    LoomValue v;
    LoomStatus status = LOOM_BAD_CALL;
    if (value_of(env, value, &a, &v)) status = loom_view_changed(h->view, now, (LoomId)item, &v, done);
    arena_free(&a);
    done_with(h);
    return (jint)status;
}

static jint n_size_changed(JNIEnv* env, jclass cls, jlong handle, jlong item) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return LOOM_BAD_CALL;
    LoomStatus status = loom_view_size_changed(h->view, (LoomId)item);
    done_with(h);
    return (jint)status;
}

static jlong n_find(JNIEnv* env, jclass cls, jlong handle, jbyteArray name) {
    (void)cls;
    Host* h = host_of(env, handle);
    if (!h) return 0;
    Arena a = {0};
    LoomId id = loom_view_find(h->view, utf8_of(env, name, &a));
    arena_free(&a);
    done_with(h);
    return (jlong)id;
}

static jdouble n_curve_at(JNIEnv* env, jclass cls, jint kind, jdouble a, jdouble b, jdouble c, jdouble d, jdouble x) {
    (void)env; (void)cls;
    LoomCurve curve = {(LoomCurveKind)kind, {a, b, c, d}};
    return loom_curve_at(&curve, x);
}

static jint n_interface(JNIEnv* env, jclass cls) {
    (void)env; (void)cls;
    return LOOM_INTERFACE;
}

#define BA "[B"
#define BB "Ljava/nio/ByteBuffer;"
static const JNINativeMethod g_methods[] = {
    {"nativeInterface", "()I", (void*)n_interface},
    {"nativeError", "()" BA, (void*)n_error},
    {"nativeHasCompiler", "()Z", (void*)n_has_compiler},
    {"nativeLoadPage", "(" BA ")J", (void*)n_load_page},
    {"nativeCompile", "(" BA BA BA "[" BA "[" BA "[" BA ")J", (void*)n_compile},
    {"nativeFreePage", "(J)V", (void*)n_free_page},
    {"nativeCreate", "(J[" BA ")J", (void*)n_create},
    {"nativeFree", "(J)V", (void*)n_free},
    {"nativeTheme", "(J[" BA "[I[" BA "[D[I[DZZZDD)I", (void*)n_theme},
    {"nativeResize", "(JDDD)I", (void*)n_resize},
    {"nativeUpdate", "(JDDZ[I)" BB, (void*)n_update},
    {"nativeEvents", "(J)" BB, (void*)n_events},
    {"nativeSet", "(JD" BA BA ")I", (void*)n_set},
    {"nativeSend", "(JD" BA BA ")I", (void*)n_send},
    {"nativeAnswer", "(JDJ" BA "Z)I", (void*)n_answer},
    {"nativeDeliver", "(JDJ" BA ")I", (void*)n_deliver},
    {"nativeWatch", "(J[" BA ")I", (void*)n_watch},
    {"nativeRowsChanged", "(JDJ[J)I", (void*)n_rows_changed},
    {"nativePointer", "(JIIIIDDDZ[J)I", (void*)n_pointer},
    {"nativeKey", "(J" BA "IJZZD)I", (void*)n_key},
    {"nativeFocus", "(JDIJ)J", (void*)n_focus},
    {"nativeScrolled", "(JDJDD)I", (void*)n_scrolled},
    {"nativeChanged", "(JDJ" BA "Z)I", (void*)n_changed},
    {"nativeSizeChanged", "(JJ)I", (void*)n_size_changed},
    {"nativeFind", "(J" BA ")J", (void*)n_find},
    {"nativeCurveAt", "(IDDDDD)D", (void*)n_curve_at},
};

__attribute__((visibility("hidden"))) int alkuloom_onload(void* vm_pointer) {
    JavaVM* vm = vm_pointer;
    g_vm = vm;
    JNIEnv* env = NULL;
    if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass cls = (*env)->FindClass(env, "org/alkugram/loom/LoomHost");
    if (!cls) return JNI_ERR;
    g_host_class = (*env)->NewGlobalRef(env, cls);
    if ((*env)->RegisterNatives(env, cls, g_methods, sizeof g_methods / sizeof g_methods[0]) != 0) return JNI_ERR;
    m_measure_text = (*env)->GetMethodID(env, cls, "measureText", "(" BB ")[D");
    m_text_at = (*env)->GetMethodID(env, cls, "textAt", "(" BB "DDDD)I");
    m_forget_text = (*env)->GetMethodID(env, cls, "forgetText", "(J)V");
    m_measure = (*env)->GetMethodID(env, cls, "measure", "(" BB ")[D");
    m_call = (*env)->GetMethodID(env, cls, "call", "(I" BB ")" BA);
    m_subscribe = (*env)->GetMethodID(env, cls, "subscribe", "(JI" BB ")" BA);
    m_unsubscribe = (*env)->GetMethodID(env, cls, "unsubscribe", "(J)V");
    m_read_rows = (*env)->GetMethodID(env, cls, "readRows", "(JJJ)" BA);
    m_string = (*env)->GetMethodID(env, cls, "string", "(" BA BB ")" BA);
    m_format = (*env)->GetMethodID(env, cls, "format", "(I" BB ")" BA);
    m_wake = (*env)->GetMethodID(env, cls, "wake", "()V");
    m_fault = (*env)->GetMethodID(env, cls, "fault", "(" BA "I" BA BA ")V");
    if (!m_measure_text || !m_text_at || !m_forget_text || !m_measure || !m_call || !m_subscribe || !m_unsubscribe ||
        !m_read_rows || !m_string || !m_format || !m_wake || !m_fault) {
        (*env)->ExceptionClear(env);
        return JNI_ERR;
    }
    return JNI_VERSION_1_6;
}
