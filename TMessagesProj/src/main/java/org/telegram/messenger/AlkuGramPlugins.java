/*
 * AlkuGram for Android — JavaScript plugins (iOS AlkuGramPlugins.swift). Each plugin runs in its own QuickJS runtime on
 * one dedicated thread and reaches the app only through the AlkuGram object: onOutgoing, onIncoming,
 * addMessageAction, sendMessage, react, notify, toast, copy, storage and console — the same API as on iOS, so the
 * same .js files work on both platforms.
 *
 *     // @name Команды
 *     // @id commands
 *     // @version 1.0
 *     // @description Короткие команды в поле ввода
 *     // @author AlkuGram
 */

package org.telegram.messenger;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;


public class AlkuGramPlugins {

    public static final class Info {
        public String id;
        public String name;
        public String version = "1.0";
        public String description = "";
        public String author = "";
        public boolean enabled;
        public String lastError;
        /** An exteraGram-style `.plugin` (Python) rather than an AlkuGram JavaScript plugin. */
        public boolean isPython;
    }

    /**
     * The AlkuGram API in JavaScript, matching the iOS object (fetch, timers, Promise handlers, settings, dialogs). Calls
     * into the app go through {@code __alkuHost(name, json)}; answers come back through {@code __alkuCall(id, args)}.
     */
    private static final String PRELUDE =
        "var __h = { out: [], inc: [], act: [] };\n" +
        "var __cb = {}; var __cbId = 0;\n" +
        "function __reg(fn) { __cbId += 1; __cb[__cbId] = fn; return __cbId; }\n" +
        "function __alkuCall(id, args) { var fn = __cb[id]; delete __cb[id]; if (fn) fn.apply(null, args || []); }\n" +
        "function __host(name, args) { var r = __alkuHost(name, JSON.stringify(args === undefined ? null : args)); return r === undefined || r === \"\" ? undefined : JSON.parse(r); }\n" +
        "var __timers = {}; var __timerId = 0;\n" +
        "globalThis.setTimeout = function (fn, ms) {\n" +
        "  var extra = Array.prototype.slice.call(arguments, 2);\n" +
        "  __timerId += 1; var id = __timerId;\n" +
        "  __timers[id] = function () { if (typeof fn === \"function\") fn.apply(null, extra); };\n" +
        "  __host(\"setTimeout\", [id, Number(ms) || 0]);\n" +
        "  return id;\n" +
        "};\n" +
        "globalThis.clearTimeout = function (id) { delete __timers[id]; };\n" +
        "function __alkuTimer(id) { var fn = __timers[id]; delete __timers[id]; if (fn) fn(); }\n" +
        "globalThis.sleep = function (ms) { return new Promise(function (resolve) { setTimeout(resolve, ms); }); };\n" +
        "var console = { log: function () { __host(\"log\", [Array.prototype.map.call(arguments, String).join(\" \")]); } };\n" +
        "console.error = console.log; console.warn = console.log; console.info = console.log; console.debug = console.log;\n" +
        "var __screens = {}; var __lastRows = {}; var __screenId = 0;\n" +
        "function __dialog(kind, title, text, initial) {\n" +
        "  return new Promise(function (resolve) { __host(\"dialog\", [__reg(resolve), kind, String(title || \"\"), String(text || \"\"), initial === undefined ? null : String(initial)]); });\n" +
        "}\n" +
        "var AlkuGram = {\n" +
        "  onOutgoing: function (fn, options) { var t = 15000; if (options && typeof options.timeout === \"number\") t = options.timeout; __h.out.push({ fn: fn, timeout: t }); },\n" +
        "  onIncoming: function (fn) { __h.inc.push(fn); },\n" +
        "  addMessageAction: function (title, fn) { __h.act.push({ title: String(title), fn: fn }); },\n" +
        "  sendMessage: function (chatId, text, replyToId) { __host(\"sendMessage\", [Number(chatId), String(text), replyToId == null ? 0 : Number(replyToId)]); },\n" +
        "  setKeepReply: function (chatId, on) { __host(\"setKeepReply\", [Number(chatId), on === undefined ? true : !!on]); },\n" +
        "  react: function (chatId, messageId, emoji) { __host(\"react\", [Number(chatId), Number(messageId), emoji == null ? \"\" : String(emoji)]); },\n" +
        "  notify: function (title, text) { __host(\"notify\", [String(title), String(text)]); },\n" +
        "  toast: function (text) { __host(\"toast\", [String(text)]); },\n" +
        "  log: function () { __host(\"log\", [Array.prototype.map.call(arguments, String).join(\" \")]); },\n" +
        "  keepAlive: function (enabled, options) { var o = options && typeof options === \"object\" ? options : {}; __host(\"keepAlive\", [!!enabled, o.always === true, typeof o.limitMinutes === \"number\" ? o.limitMinutes : 0]); },\n" +
        "  copy: function (text) { __host(\"copy\", [String(text)]); },\n" +
        "  sendRequest: function (request, params, fn) {\n" +
        "    var body = request; var cb = params;\n" +
        "    if (typeof request === \"string\") { body = params || {}; body._ = request; cb = fn; }\n" +
        "    var id = typeof cb === \"function\" ? __reg(cb) : 0;\n" +
        "    __host(\"sendRequest\", [id, body]);\n" +
        "    return id;\n" +
        "  },\n" +
        "  storage: {\n" +
        "    get: function (key) { var v = __host(\"storageGet\", [String(key)]); return v === undefined || v === null ? undefined : v; },\n" +
        "    set: function (key, value) { __host(\"storageSet\", [String(key), value === undefined ? null : value]); }\n" +
        "  },\n" +
        "  getSetting: function (key, fallback) { var v = __host(\"storageGet\", [String(key)]); return v === undefined || v === null ? (fallback === undefined ? null : fallback) : v; },\n" +
        "  setSetting: function (key, value) { AlkuGram.storage.set(key, value); },\n" +
        "  settings: function (provider) { __screens.settings = provider; __host(\"settingsRegistered\", []); },\n" +
        "  getInputText: function () { return new Promise(function (resolve) { __host(\"getInputText\", [__reg(function (text) { resolve(text); })]); }); },\n" +
        "  setInputText: function (text, chatId) { __host(\"setInputText\", [String(text), chatId == null ? null : Number(chatId)]); },\n" +
        "  ui: {\n" +
        "    openMenu: function (title, provider) { __screenId += 1; var id = \"menu-\" + __screenId; __screens[id] = provider; __host(\"openScreen\", [id, String(title)]); },\n" +
        "    openSettings: function () { __host(\"openScreen\", [\"settings\", null]); },\n" +
        "    alert: function (title, text) { return __dialog(\"alert\", title, text); },\n" +
        "    confirm: function (title, text) { return __dialog(\"confirm\", title, text); },\n" +
        "    prompt: function (title, text, initial) { return __dialog(\"prompt\", title, text, initial); }\n" +
        "  }\n" +
        "};\n" +
        "function __headers(map) {\n" +
        "  return {\n" +
        "    get: function (name) { var v = map[String(name).toLowerCase()]; return v === undefined ? null : v; },\n" +
        "    has: function (name) { return map[String(name).toLowerCase()] !== undefined; },\n" +
        "    forEach: function (fn) { Object.keys(map).forEach(function (k) { fn(map[k], k); }); },\n" +
        "    raw: map\n" +
        "  };\n" +
        "}\n" +
        "globalThis.fetch = function (input, init) {\n" +
        "  init = init || {};\n" +
        "  var url = typeof input === \"string\" ? input : (input && input.url);\n" +
        "  var body = init.body;\n" +
        "  var headers = Object.assign({}, init.headers || {});\n" +
        "  if (body !== undefined && body !== null && typeof body !== \"string\") {\n" +
        "    body = JSON.stringify(body);\n" +
        "    if (!Object.keys(headers).some(function (k) { return k.toLowerCase() === \"content-type\"; })) headers[\"Content-Type\"] = \"application/json\";\n" +
        "  }\n" +
        "  return new Promise(function (resolve, reject) {\n" +
        "    __host(\"fetch\", [__reg(function (error, status, responseHeaders, text, finalUrl) {\n" +
        "      if (error) { reject(new TypeError(String(error))); return; }\n" +
        "      resolve({\n" +
        "        status: status, ok: status >= 200 && status < 300, url: finalUrl,\n" +
        "        headers: __headers(responseHeaders || {}),\n" +
        "        text: function () { return Promise.resolve(text); },\n" +
        "        json: function () { return new Promise(function (ok, fail) { try { ok(JSON.parse(text)); } catch (e) { fail(e); } }); }\n" +
        "      });\n" +
        "    }), { url: url, method: init.method || \"GET\", headers: headers, body: body === undefined ? null : body, timeout: init.timeout || null }]);\n" +
        "  });\n" +
        "};\n" +
        "AlkuGram.fetch = globalThis.fetch;\n" +
        "function __alkuRunOut(start, text, chat) {\n" +
        "  var current = text;\n" +
        "  for (var i = start; i < __h.out.length; i++) {\n" +
        "    var h = __h.out[i];\n" +
        "    var r = h.fn(current, chat);\n" +
        "    if (r && typeof r.then === \"function\") return { promise: r, next: i + 1, current: current, timeout: h.timeout };\n" +
        "    if (r === false) return { cancel: true };\n" +
        "    if (typeof r === \"string\") current = r;\n" +
        "  }\n" +
        "  return { text: current };\n" +
        "}\n" +
        "function __alkuSettle(s, chat, token) {\n" +
        "  if (!s.promise) return s;\n" +
        "  s.promise.then(function (v) {\n" +
        "    if (v === false) { __host(\"outgoingDone\", [token, { cancel: true }]); return; }\n" +
        "    var n = __alkuRunOut(s.next, typeof v === \"string\" ? v : s.current, chat);\n" +
        "    if (n.promise) { __alkuSettle(n, chat, token); __host(\"outgoingTimeout\", [token, n.timeout]); } else __host(\"outgoingDone\", [token, n]);\n" +
        "  }, function (e) {\n" +
        "    __host(\"outgoingDone\", [token, { error: String((e && e.message) || e) }]);\n" +
        "  });\n" +
        "  return { pending: true, timeout: s.timeout };\n" +
        "}\n" +
        "function __alkuOutgoing(text, chat, token) { var r = __alkuSettle(__alkuRunOut(0, text, chat), chat, token); if (chat.keepReply === true && r && typeof r === \"object\") r.keepReply = true; return r; }\n" +
        "function __alkuIncoming(m) { for (var i = 0; i < __h.inc.length; i++) { __h.inc[i](m); } }\n" +
        "function __alkuActions() { return __h.act.map(function (a) { return a.title; }); }\n" +
        "function __alkuRunAction(i, m) { __h.act[i].fn(m); }\n" +
        "function __alkuHas(kind) { return __h[kind].length > 0; }\n" +
        "function __alkuScreenRows(id) {\n" +
        "  var p = __screens[id];\n" +
        "  if (!p) return null;\n" +
        "  var list = typeof p === \"function\" ? p() : p;\n" +
        "  if (!Array.isArray(list)) return [];\n" +
        "  __lastRows[id] = list;\n" +
        "  return list.map(function (row) {\n" +
        "    row = row || {};\n" +
        "    var item = { type: row.type || \"text\", text: String(row.text || row.title || \"\") };\n" +
        "    if (row.subtext != null) item.subtext = String(row.subtext);\n" +
        "    if (row.key != null) { item.key = String(row.key); if (row[\"default\"] !== undefined) item[\"default\"] = row[\"default\"]; }\n" +
        "    if (Array.isArray(row.items)) item.items = row.items.map(String);\n" +
        "    return item;\n" +
        "  });\n" +
        "}\n" +
        "function __alkuScreenChange(id, key, value) { (__lastRows[id] || []).forEach(function (r) { if (r && r.key === key && typeof r.onChange === \"function\") r.onChange(value); }); }\n" +
        "function __alkuScreenClick(id, index) { var r = (__lastRows[id] || [])[index]; if (r && typeof r.onClick === \"function\") r.onClick(); }\n" +
        "function __alkuHasSettings() { return __screens.settings !== undefined; }\n" +
        "// AlkuGram.player: the music player API (as on iOS), shared with Python's alkugram_player.\n" +
        "function __nativePlayer(command, json) { var r = __alkuHost(\"player\", JSON.stringify([command, json])); return r === undefined || r === null ? \"\" : r; }\n" +
        "var __playerHandlers = { buttons: {}, providers: {}, listener: null, callbacks: {}, next: 0 };\n" +
        "function __playerCall(command, payload) {\n" +
        "  var raw = __nativePlayer(\"player.\" + command, JSON.stringify(payload || {}));\n" +
        "  return raw ? JSON.parse(raw) : null;\n" +
        "}\n" +
        "function __playerAwait(command, payload) {\n" +
        "  return new Promise(function (resolve) {\n" +
        "    __playerHandlers.next += 1;\n" +
        "    payload.token = __playerHandlers.next;\n" +
        "    __playerHandlers.callbacks[payload.token] = resolve;\n" +
        "    __playerCall(command, payload);\n" +
        "  });\n" +
        "}\n" +
        "function __playerControl(action, value) { __playerCall(\"control\", { action: action, value: value }); }\n" +
        "AlkuGram.player = {\n" +
        "  setStyle: function (style) {\n" +
        "    var values = {};\n" +
        "    Object.keys(style || {}).forEach(function (key) {\n" +
        "      var snake = key.replace(/[A-Z]/g, function (c) { return \"_\" + c.toLowerCase(); });\n" +
        "      values[snake] = style[key];\n" +
        "    });\n" +
        "    if (Object.keys(values).length === 0) { values.background = \"cover\"; }\n" +
        "    __playerCall(\"style\", { values: values });\n" +
        "  },\n" +
        "  clearStyle: function () { __playerCall(\"style\", { values: {} }); },\n" +
        "  addButton: function (id, title, onClick, options) {\n" +
        "    __playerHandlers.buttons[String(id)] = onClick;\n" +
        "    __playerCall(\"add_button\", { id: String(id), title: String(title), icon: options && options.icon });\n" +
        "  },\n" +
        "  removeButton: function (id) {\n" +
        "    delete __playerHandlers.buttons[String(id)];\n" +
        "    __playerCall(\"remove_button\", { id: String(id) });\n" +
        "  },\n" +
        "  on: function (fn, options) {\n" +
        "    __playerHandlers.listener = fn;\n" +
        "    __playerCall(\"listen\", { enabled: true, position: !!(options && options.position) });\n" +
        "  },\n" +
        "  off: function () { __playerHandlers.listener = null; __playerCall(\"listen\", { enabled: false }); },\n" +
        "  current: function () { var data = __playerCall(\"current\"); return data && data.track ? data : null; },\n" +
        "  info: function () { return __playerCall(\"info\"); },\n" +
        "  play: function () { __playerControl(\"play\"); },\n" +
        "  pause: function () { __playerControl(\"pause\"); },\n" +
        "  toggle: function () { __playerControl(\"toggle\"); },\n" +
        "  next: function () { __playerControl(\"next\"); },\n" +
        "  previous: function () { __playerControl(\"previous\"); },\n" +
        "  seek: function (seconds) { __playerControl(\"seek\", Number(seconds)); },\n" +
        "  stop: function () { __playerControl(\"stop\"); },\n" +
        "  registerProvider: function (provider) {\n" +
        "    var id = String(provider.id);\n" +
        "    __playerHandlers.providers[id] = provider;\n" +
        "    __playerCall(\"register_provider\", { id: id, name: String(provider.name || id), icon: provider.icon, resolve: typeof provider.resolve === \"function\" });\n" +
        "  },\n" +
        "  unregisterProvider: function (id) {\n" +
        "    delete __playerHandlers.providers[String(id)];\n" +
        "    __playerCall(\"unregister_provider\", { id: String(id) });\n" +
        "  },\n" +
        "  openSearch: function (providerId, query) { __playerCall(\"open_search\", { provider: providerId, query: query }); },\n" +
        "  addTab: function (providerId) { __playerCall(\"add_tab\", { provider: providerId }); },\n" +
        "  removeTab: function (providerId) { __playerCall(\"remove_tab\", { provider: providerId }); },\n" +
        "  playTracks: function (tracks, options) {\n" +
        "    options = options || {};\n" +
        "    __playerCall(\"play\", { tracks: tracks, start: options.start || 0, provider: options.provider, open: options.open !== false });\n" +
        "  },\n" +
        "  sendTrack: function (track, options) {\n" +
        "    options = options || {};\n" +
        "    return __playerAwait(\"send\", { track: track, peer: options.peer, provider: options.provider });\n" +
        "  },\n" +
        "  openAuth: function (url, callbackScheme, options) {\n" +
        "    return __playerAwait(\"auth\", { url: String(url), scheme: callbackScheme, ephemeral: !!(options && options.ephemeral) }).then(function (result) {\n" +
        "      if (result && result.url) { return result.url; }\n" +
        "      throw new Error((result && result.error) || \"failed\");\n" +
        "    });\n" +
        "  },\n" +
        "  openUrl: function (url) { __playerCall(\"open_url\", { url: String(url) }); }\n" +
        "};\n" +
        "// Called by the app: runs the plugin's own function for the player and reports what it returned.\n" +
        "globalThis.__alkuPlayerInvoke = function (json, done) {\n" +
        "  var data = JSON.parse(json);\n" +
        "  function finish(value) { done(value === undefined || value === null ? \"\" : JSON.stringify(value)); }\n" +
        "  function fail(error) { done(JSON.stringify({ error: String((error && error.message) || error) })); }\n" +
        "  try {\n" +
        "    if (data.kind === \"search\" || data.kind === \"resolve\") {\n" +
        "      var provider = __playerHandlers.providers[data.provider];\n" +
        "      if (!provider) { fail(\"no such service\"); return; }\n" +
        "      var result = data.kind === \"search\" ? provider.search(data.query, data.page) : (provider.resolve ? provider.resolve(data.track) : null);\n" +
        "      Promise.resolve(result).then(function (value) { finish(data.kind === \"search\" ? (value || []) : value); }, fail);\n" +
        "      return;\n" +
        "    }\n" +
        "    if (data.kind === \"button\") {\n" +
        "      var onClick = __playerHandlers.buttons[data.id];\n" +
        "      if (onClick) { onClick(data.track); }\n" +
        "    } else if (data.kind === \"event\") {\n" +
        "      if (__playerHandlers.listener) { __playerHandlers.listener(data.event, data.data); }\n" +
        "    } else if (data.kind === \"callback\") {\n" +
        "      var callback = __playerHandlers.callbacks[data.token];\n" +
        "      delete __playerHandlers.callbacks[data.token];\n" +
        "      if (callback) { callback(data.result); }\n" +
        "    }\n" +
        "  } catch (e) {\n" +
        "    console.log(\"player \" + data.kind + \": \" + e);\n" +
        "  }\n" +
        "  finish(null);\n" +
        "};\n" +
        "function __alkuPlayerRun(json, token) { __alkuPlayerInvoke(json, function (r) { __host(\"playerDone\", [token, r]); }); }\n" +
        "// Loom screens (as on iOS): Loom source drawn natively. The document talks back with emit(name, ...): the event goes to\n" +
        "// options.onEvent(name, args, screen); emit(\"setting\", key, value) also saves the plugin setting.\n" +
        "var __loomScreens = {}; var __loomSettingsOptions = null;\n" +
        "function __loomCall(command, payload) {\n" +
        "  var reply = __host(\"loom\", [command, payload]) || {};\n" +
        "  if (reply.error) { throw new Error(\"Loom: \" + reply.error); }\n" +
        "  return reply;\n" +
        "}\n" +
        "function __loomHandle(id) {\n" +
        "  return {\n" +
        "    id: id,\n" +
        "    set: function (name, value) { __loomCall(\"set\", { id: id, name: String(name), value: value === undefined ? null : value }); },\n" +
        "    close: function () { __loomCall(\"close\", { id: id }); }\n" +
        "  };\n" +
        "}\n" +
        "globalThis.__alkuLoomEvent = function (id, name, args) {\n" +
        "  var options = __loomScreens[id] || (/#settings$/.test(id) ? __loomSettingsOptions : null);\n" +
        "  if (!options) { return; }\n" +
        "  if (name === \"setting\" && args.length >= 2) { AlkuGram.storage.set(String(args[0]), args[1]); }\n" +
        "  if (name === \"close\") {\n" +
        "    delete __loomScreens[id];\n" +
        "    if (options.onClose) { options.onClose(); }\n" +
        "    return;\n" +
        "  }\n" +
        "  if (options.onEvent) { options.onEvent(name, args, __loomHandle(id)); }\n" +
        "};\n" +
        "globalThis.__alkuLoomSettingsState = function () {\n" +
        "  var state = __loomSettingsOptions && __loomSettingsOptions.state;\n" +
        "  if (typeof state === \"function\") { state = state(); }\n" +
        "  return JSON.stringify(state || {});\n" +
        "};\n" +
        "AlkuGram.ui.openLoom = function (source, options) {\n" +
        "  options = options || {};\n" +
        "  var state = typeof options.state === \"function\" ? options.state() : (options.state || {});\n" +
        "  var reply = __loomCall(\"open\", { source: String(source), title: options.title, state: state });\n" +
        "  __loomScreens[reply.id] = options;\n" +
        "  return __loomHandle(reply.id);\n" +
        "};\n" +
        "// AlkuGram.ui.setFestive / setParticles / setFilter / setFlow (as on iOS): the native effects Python's alkugram_ui\n" +
        "// drives, owned by this plugin and turned off when it unloads. Values use the same keys as Python.\n" +
        "function __nativeUI(command, enabled, values) { __host(\"nativeUI\", [command, !!enabled, values || {}]); }\n" +
        "AlkuGram.ui.setFestive = function (values) { __nativeUI(\"festive\", true, values); };\n" +
        "AlkuGram.ui.clearFestive = function () { __nativeUI(\"festive\", false); };\n" +
        "AlkuGram.ui.setParticles = function (values) { __nativeUI(\"ui_particles\", true, values); };\n" +
        "AlkuGram.ui.clearParticles = function () { __nativeUI(\"ui_particles\", false); };\n" +
        "AlkuGram.ui.setFilter = function (values) { __nativeUI(\"ui_filter\", true, values); };\n" +
        "AlkuGram.ui.clearFilter = function () { __nativeUI(\"ui_filter\", false); };\n" +
        "AlkuGram.ui.setFlow = function (values) { __nativeUI(\"ui_flow\", true, values); };\n" +
        "AlkuGram.ui.clearFlow = function () { __nativeUI(\"ui_flow\", false); };\n" +
        "AlkuGram.settingsLoom = function (source, options) {\n" +
        "  __loomCall(\"settings\", { source: String(source) });\n" +
        "  __loomSettingsOptions = options || {};\n" +
        "};\n";

    private static final class Loaded {
        final Info info;
        final AlkuGramJs js;
        boolean hasOutgoing;
        boolean hasIncoming;
        boolean hasSettings;
        ArrayList<String> actions = new ArrayList<>();

        Loaded(Info info, AlkuGramJs js) {
            this.info = info;
            this.js = js;
        }
    }

    private static final DispatchQueue jsQueue = new DispatchQueue("AlkuGramPlugins");
    private static final Map<String, Loaded> loaded = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final Map<String, String> errors = Collections.synchronizedMap(new LinkedHashMap<>());
    private static boolean initialized;

    private static final String ENABLED_KEY = "alkugram.plugins.enabled";
    private static final String STORAGE_PREFIX = "alkugram.plugins.storage.";
    private static final String CHANNEL_ID = "alkugram_plugins";

    // region Files

    private static File directory() {
        File dir = new File(ApplicationLoader.getFilesDirFixed(), "alkugram-plugins");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static File file(String id) {
        return new File(directory(), id + (id.startsWith("py-") ? ".plugin" : ".js"));
    }

    private static Set<String> enabledIds() {
        return new HashSet<>(AlkuGramConfig.getPreferences().getStringSet(ENABLED_KEY, Collections.emptySet()));
    }

    private static void setEnabledIds(Set<String> ids) {
        AlkuGramConfig.getPreferences().edit().putStringSet(ENABLED_KEY, new HashSet<>(ids)).apply();
    }

    public static String source(String id) {
        try (FileInputStream in = new FileInputStream(file(id))) {
            byte[] bytes = new byte[(int) file(id).length()];
            int read = 0;
            while (read < bytes.length) {
                int n = in.read(bytes, read, bytes.length - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            return new String(bytes, 0, read, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** A JavaScript plugin ("// @name …") or an exteraGram .plugin (Python). */
    public static Info parseInfo(String source) {
        final Info info = parseJavaScriptInfo(source);
        return info != null ? info : parsePythonInfo(source);
    }

    /** exteraGram plugin metadata: top-level {@code __id__ = "…"}, {@code __name__ = "…"} and so on (iOS). */
    public static Info parsePythonInfo(String source) {
        if (source == null || !source.contains("BasePlugin")) {
            return null;
        }
        final Map<String, String> fields = new LinkedHashMap<>();
        for (String line : source.split("\n", -1)) {
            final String trimmed = line.trim();
            final int equals = trimmed.indexOf('=');
            if (!trimmed.startsWith("__") || equals < 0) {
                continue;
            }
            final String key = trimmed.substring(0, equals).trim();
            if (!key.startsWith("__") || !key.endsWith("__") || key.length() <= 4) {
                continue;
            }
            final String value = trimmed.substring(equals + 1).trim();
            if (value.isEmpty() || (value.charAt(0) != '"' && value.charAt(0) != '\'')) {
                continue;
            }
            final int close = value.indexOf(value.charAt(0), 1);
            if (close < 0) {
                continue;
            }
            fields.put(key.substring(2, key.length() - 2), value.substring(1, close));
        }
        final String name = fields.get("name");
        final String rawId = fields.get("id");
        if (TextUtils.isEmpty(name) || TextUtils.isEmpty(rawId)) {
            return null;
        }
        final StringBuilder id = new StringBuilder("py-");
        for (char c : rawId.toLowerCase(Locale.ROOT).toCharArray()) {
            id.append(Character.isLetterOrDigit(c) ? c : '-');
        }
        final Info info = new Info();
        info.id = id.toString();
        info.name = name;
        info.isPython = true;
        if (fields.containsKey("version")) info.version = fields.get("version");
        if (fields.containsKey("description")) info.description = fields.get("description");
        if (fields.containsKey("author")) info.author = fields.get("author");
        return info;
    }

    /** Same header parsing as iOS: "// @key value" lines among the first 40; @name is required. */
    public static Info parseJavaScriptInfo(String source) {
        if (source == null) {
            return null;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        String[] lines = source.split("\n", -1);
        for (int i = 0; i < Math.min(40, lines.length); i++) {
            String trimmed = lines[i].trim();
            if (!trimmed.startsWith("//")) {
                continue;
            }
            String body = trimmed.substring(2).trim();
            int space = body.indexOf(' ');
            if (!body.startsWith("@") || space < 0) {
                continue;
            }
            fields.put(body.substring(1, space), body.substring(space).trim());
        }
        String name = fields.get("name");
        if (TextUtils.isEmpty(name)) {
            return null;
        }
        String rawId = fields.containsKey("id") ? fields.get("id") : name;
        StringBuilder id = new StringBuilder();
        for (char c : rawId.toLowerCase(Locale.ROOT).toCharArray()) {
            id.append(Character.isLetterOrDigit(c) ? c : '-');
        }
        Info info = new Info();
        info.id = id.length() == 0 ? "plugin-" + Math.abs(name.hashCode()) : id.toString();
        info.name = name;
        if (fields.containsKey("version")) info.version = fields.get("version");
        if (fields.containsKey("description")) info.description = fields.get("description");
        if (fields.containsKey("author")) info.author = fields.get("author");
        return info;
    }

    public static ArrayList<Info> installed() {
        Set<String> enabled = enabledIds();
        ArrayList<Info> result = new ArrayList<>();
        File[] files = directory().listFiles();
        if (files != null) {
            for (File f : files) {
                final boolean python = f.getName().endsWith(".plugin");
                if (!f.getName().endsWith(".js") && !python) {
                    continue;
                }
                String id = f.getName().substring(0, f.getName().length() - (python ? 7 : 3));
                Info info = python ? parsePythonInfo(source(id)) : parseJavaScriptInfo(source(id));
                if (info == null) {
                    continue;
                }
                info.id = id;
                info.enabled = enabled.contains(id);
                info.lastError = python ? AlkuGramPython.error(id) : errors.get(id);
                result.add(info);
            }
        }
        Collections.sort(result, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return result;
    }

    // region Keep the reply (AlkuGram iOS 13.2)

    /** Chats whose reply bar stays after every send until turned off; and the one send now (by dialog id). */
    private static final java.util.Set<Long> keepReplyChats = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final java.util.Set<Long> keepReplyOnce = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    public static void setKeepReply(long dialogId, boolean enabled) {
        if (enabled) keepReplyChats.add(dialogId); else keepReplyChats.remove(dialogId);
    }

    public static void requestKeepReplyOnce(long dialogId) {
        keepReplyOnce.add(dialogId);
    }

    /** Called when the composer is cleared after a send: true keeps the reply bar. Consumes a one-shot request. */
    public static boolean takeKeepReply(long dialogId) {
        final boolean once = keepReplyOnce.remove(dialogId);
        return once || keepReplyChats.contains(dialogId);
    }

    /** {@code chat.type} for plugins: private, group, channel, secret. */
    static String chatType(long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) return "secret";
        if (dialogId > 0) return "private";
        final TLGen_Chat chat = MessagesController.getInstance(UserConfig.selectedAccount).getChat(-dialogId);
        if (chat == null) return "other";
        // As on iOS (the peer's namespace): supergroups are "channel" too, their messages need channels.* methods.
        return ChatObject.isChannel(chat) ? "channel" : "group";
    }

    // endregion

    /** Installs (or replaces) a plugin and enables it; null for a file without "// @name". */
    public static Info install(String source) {
        Info info = parseInfo(source);
        if (info == null) {
            return null;
        }
        try (FileOutputStream out = new FileOutputStream(file(info.id))) {
            out.write(source.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
        Set<String> enabled = enabledIds();
        enabled.add(info.id);
        setEnabledIds(enabled);
        reload(info.id);
        return info;
    }

    public static void remove(String id) {
        file(id).delete();
        Set<String> enabled = enabledIds();
        enabled.remove(id);
        setEnabledIds(enabled);
        AlkuGramConfig.getPreferences().edit().remove(STORAGE_PREFIX + id).apply();
        if (id.startsWith("py-")) {
            AlkuGramPython.removeSettings(id);
        }
        reload(id);
    }

    public static void setEnabled(String id, boolean isEnabled) {
        Set<String> enabled = enabledIds();
        if (isEnabled) {
            enabled.add(id);
        } else {
            enabled.remove(id);
        }
        setEnabledIds(enabled);
        reload(id);
    }

    // endregion

    // region Lifecycle

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        // Off the main thread and a moment after the start: the plugins' sources are files, and their engines (JS,
        // Python) would compete with the app's cold start for the CPU.
        jsQueue.postRunnable(() -> {
            for (String id : enabledIds()) {
                reload(id);
            }
        }, 1000);
    }

    private static void notifyUpdated() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged, "alkugram.plugins"));
    }

    private static void reload(String id) {
        // Its Loom screens close (iOS closeAll(owner)); a reloaded plugin registers its settings page again.
        loomSettings.remove(id);
        AndroidUtilities.runOnUIThread(() -> org.telegram.ui.AlkuGram.AlkuGramLoom.closeAll(id));
        // What the plugin set up in the music player goes away; a reloaded plugin sets it up again on load.
        AlkuGramPluginMusic.removeAll(id);
        // So does its background keep-alive request (iOS plugin_unloaded); a reloaded plugin asks again on load.
        AlkuGramBackground.setPluginRequest(id, null, 0);
        // And the interface effects it turned on (festive, particles, filter, flow).
        AlkuGramUIEffects.removeOwner(id);
        final boolean enabled = enabledIds().contains(id);
        final String source = enabled ? source(id) : null;
        if (id.startsWith("py-")) {
            AlkuGramPython.reload(id, source, AlkuGramPlugins::notifyUpdated);
            return;
        }
        jsQueue.postRunnable(() -> {
            Loaded old = loaded.remove(id);
            if (old != null) {
                try {
                    old.js.close();
                } catch (Exception ignore) {
                }
            }
            errors.remove(id);
            Info info = parseJavaScriptInfo(source);
            if (source != null && info != null) {
                info.id = id;
                info.enabled = true;
                AlkuGramJs js = null;
                try {
                    js = AlkuGramJs.create(createHost(id));
                    js.evaluate(PRELUDE, "alkugram.js", 5000);
                    js.evaluate(source, id + ".js", 10_000);
                    Loaded plugin = new Loaded(info, js);
                    refreshHooks(plugin);
                    loaded.put(id, plugin);
                } catch (Throwable e) {
                    errors.put(id, String.valueOf(e.getMessage()));
                    FileLog.e("AlkuGramPlugins " + id + ": " + e);
                    if (js != null) {
                        try {
                            js.close();
                        } catch (Exception ignore) {
                        }
                    }
                }
            }
            notifyUpdated();
        });
    }

    private static void refreshHooks(Loaded plugin) throws Exception {
        plugin.hasOutgoing = "true".equals(plugin.js.evaluate("__alkuHas('out')"));
        plugin.hasIncoming = "true".equals(plugin.js.evaluate("__alkuHas('inc')"));
        plugin.hasSettings = "true".equals(plugin.js.evaluate("__alkuHasSettings()"));
        plugin.actions.clear();
        JSONArray titles = new JSONArray(String.valueOf(plugin.js.evaluate("__alkuActions()")));
        for (int i = 0; i < titles.length(); i++) {
            plugin.actions.add(titles.getString(i));
        }
    }

    private static void recordError(String id, Throwable e) {
        errors.put(id, String.valueOf(e.getMessage()));
        FileLog.e("AlkuGramPlugins " + id + ": " + e);
    }

    // endregion

    // region Hooks

    private static <T> T runSync(java.util.concurrent.Callable<T> callable, T fallback) {
        if (Thread.currentThread() == jsQueue) {
            try {
                return callable.call();
            } catch (Exception e) {
                return fallback;
            }
        }
        AtomicReference<T> result = new AtomicReference<>(fallback);
        CountDownLatch latch = new CountDownLatch(1);
        jsQueue.postRunnable(() -> {
            try {
                result.set(callable.call());
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                latch.countDown();
            }
        });
        try {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                // The UI never waits on a busy plugin queue (a plugin loading, a long hook) long enough for an ANR:
                // past the limit the action goes on as if no plugin had answered.
                if (!latch.await(UI_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    FileLog.e("AlkuGram plugins: no answer in " + UI_WAIT_MS + " ms, going on without it");
                }
            } else {
                latch.await();
            }
        } catch (InterruptedException ignore) {
        }
        return result.get();
    }

    private static final long UI_WAIT_MS = 1500;

    private static boolean anyOutgoing() {
        synchronized (loaded) {
            for (Loaded plugin : loaded.values()) {
                if (plugin.hasOutgoing) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returned by {@link #processOutgoing} when a handler answered with a Promise: the message is not sent now. The rest
     * of the chain runs when it settles and the result is sent then; if it fails or times out the original text goes
     * back into the composer (iOS behaviour). Compare by identity.
     */
    public static final String PENDING = new String("alkugram.plugins.pending");

    private static final class Outgoing {
        final int token;
        final ArrayList<Loaded> plugins;
        int nextPlugin;
        final long chatId;
        final String chatTitle;
        final int replyToId;
        final String original;
        MessageObject reply;
        String pluginName;

        Outgoing(int token, ArrayList<Loaded> plugins, long chatId, String chatTitle, int replyToId, String original) {
            this.token = token;
            this.plugins = plugins;
            this.chatId = chatId;
            this.chatTitle = chatTitle;
            this.replyToId = replyToId;
            this.original = original;
        }
    }

    private static final Map<Integer, Outgoing> pendingOutgoing = Collections.synchronizedMap(new java.util.HashMap<>());
    private static int nextOutgoingToken;

    /**
     * Runs every enabled plugin's outgoing handler over the text (plugins sorted by id, like iOS), then the Python send
     * hooks. Returns null when a plugin cancels sending, {@link #PENDING} when a handler is still working, the same
     * string when nothing changed.
     */
    public static String processOutgoing(String text, long chatId, String chatTitle) {
        return processOutgoing(text, chatId, chatTitle, 0);
    }

    public static String processOutgoing(String text, long chatId, String chatTitle, MessageObject reply) {
        final String afterJavaScript = processOutgoingJavaScript(text, chatId, chatTitle, reply != null ? reply.getId() : 0, reply);
        if (afterJavaScript == null || afterJavaScript == PENDING) {
            return afterJavaScript;
        }
        return AlkuGramPython.processOutgoing(afterJavaScript, chatId, reply);
    }

    /**
     * {@link #processOutgoing(String, long, String, MessageObject)} for the composer, keeping its formatting: returns
     * null (cancelled), {@link #PENDING}, the given text itself while nothing changed, the new plain text once a plugin
     * changed it, or the text with the styles a Python plugin set as entities (spans the send turns back into
     * entities), so styled text goes out as one normal message instead of a plugin re-sending it through the API.
     */
    public static CharSequence processOutgoingStyled(CharSequence text, ArrayList<TLRPC.MessageEntity> entities, long chatId, String chatTitle, MessageObject reply) {
        final String original = text.toString();
        final String afterJavaScript = processOutgoingJavaScript(original, chatId, chatTitle, reply != null ? reply.getId() : 0, reply);
        if (afterJavaScript == null || afterJavaScript == PENDING) {
            return afterJavaScript;
        }
        final boolean unchanged = afterJavaScript.equals(original);
        final AlkuGramPython.Outgoing result = AlkuGramPython.processOutgoing(afterJavaScript, unchanged ? entities : null, chatId, reply);
        if (result == null) {
            return null;
        }
        if (result.entities == null) {
            return unchanged && original.equals(result.text) ? text : result.text;
        }
        final android.text.SpannableStringBuilder styled = new android.text.SpannableStringBuilder(result.text);
        applyEntities(styled, result.entities);
        return styled;
    }

    /** Entities as composer spans, the way a draft is restored into the field. */
    private static void applyEntities(android.text.SpannableStringBuilder text, ArrayList<TLRPC.MessageEntity> entities) {
        MediaDataController.sortEntities(entities);
        for (TLRPC.MessageEntity entity : entities) {
            final int start = entity.offset;
            final int end = entity.offset + entity.length;
            if (start < 0 || end > text.length() || start >= end) {
                continue;
            }
            int flag = 0;
            if (entity instanceof TLRPC.TL_messageEntityBold) {
                flag = org.telegram.ui.Components.TextStyleSpan.FLAG_STYLE_BOLD;
            } else if (entity instanceof TLRPC.TL_messageEntityItalic) {
                flag = org.telegram.ui.Components.TextStyleSpan.FLAG_STYLE_ITALIC;
            } else if (entity instanceof TLRPC.TL_messageEntityStrike) {
                flag = org.telegram.ui.Components.TextStyleSpan.FLAG_STYLE_STRIKE;
            } else if (entity instanceof TLRPC.TL_messageEntityUnderline) {
                flag = org.telegram.ui.Components.TextStyleSpan.FLAG_STYLE_UNDERLINE;
            } else if (entity instanceof TLRPC.TL_messageEntitySpoiler) {
                flag = org.telegram.ui.Components.TextStyleSpan.FLAG_STYLE_SPOILER;
            } else if (entity instanceof TLRPC.TL_messageEntityCode || entity instanceof TLRPC.TL_messageEntityPre) {
                flag = org.telegram.ui.Components.TextStyleSpan.FLAG_STYLE_MONO;
            }
            if (flag != 0) {
                final org.telegram.ui.Components.TextStyleSpan.TextStyleRun run = new org.telegram.ui.Components.TextStyleSpan.TextStyleRun();
                run.flags |= flag;
                MediaDataController.addStyleToText(new org.telegram.ui.Components.TextStyleSpan(run), start, end, text, true);
            } else if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
                text.setSpan(new org.telegram.ui.Components.URLSpanReplacement(entity.url), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (entity instanceof TLRPC.TL_messageEntityMentionName) {
                text.setSpan(new org.telegram.ui.Components.URLSpanUserMention("" + ((TLRPC.TL_messageEntityMentionName) entity).user_id, 3), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (entity instanceof TLRPC.TL_messageEntityBlockquote) {
                org.telegram.ui.Components.QuoteSpan.putQuoteToEditable(text, start, end, entity.collapsed);
            } else if (entity instanceof TLRPC.TL_messageEntityCustomEmoji) {
                text.setSpan(new org.telegram.ui.Components.AnimatedEmojiSpan(((TLRPC.TL_messageEntityCustomEmoji) entity).document_id, null), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    public static String processOutgoing(String text, long chatId, String chatTitle, int replyToId) {
        final String afterJavaScript = processOutgoingJavaScript(text, chatId, chatTitle, replyToId, null);
        if (afterJavaScript == null || afterJavaScript == PENDING) {
            return afterJavaScript;
        }
        return AlkuGramPython.processOutgoing(afterJavaScript, chatId);
    }

    private static String processOutgoingJavaScript(String text, long chatId, String chatTitle, int replyToId, MessageObject reply) {
        if (!anyOutgoing()) {
            return text;
        }
        return runSync(() -> {
            ArrayList<Loaded> plugins;
            synchronized (loaded) {
                plugins = new ArrayList<>(loaded.values());
            }
            Collections.sort(plugins, (a, b) -> a.info.id.compareTo(b.info.id));
            final Outgoing outgoing = new Outgoing(++nextOutgoingToken, plugins, chatId, chatTitle, replyToId, text);
            outgoing.reply = reply;
            return runOutgoing(outgoing, text);
        }, text);
    }

    /** On the JS queue: the chain from {@code outgoing.nextPlugin}. Returns the text, null (cancel) or PENDING. */
    private static String runOutgoing(Outgoing outgoing, String text) {
        String current = text;
        while (outgoing.nextPlugin < outgoing.plugins.size()) {
            final Loaded plugin = outgoing.plugins.get(outgoing.nextPlugin);
            outgoing.nextPlugin++;
            if (!plugin.hasOutgoing || loaded.get(plugin.info.id) != plugin) {
                continue;
            }
            try {
                final JSONObject chat = new JSONObject();
                chat.put("id", outgoing.chatId);
                chat.put("title", outgoing.chatTitle == null ? "" : outgoing.chatTitle);
                if (outgoing.replyToId != 0) {
                    chat.put("replyToId", outgoing.replyToId);
                }
                chat.put("type", chatType(outgoing.chatId));
                final String raw = plugin.js.evaluate("__alkuOutgoing(" + JSONObject.quote(current) + ", " + chat + ", " + outgoing.token + ")", plugin.info.id + ".js", 5000);
                final JSONObject result = new JSONObject(raw == null ? "{}" : raw);
                if (result.optBoolean("keepReply")) {
                    requestKeepReplyOnce(outgoing.chatId);
                }
                if (result.optBoolean("cancel")) {
                    return null;
                }
                if (result.optBoolean("pending")) {
                    outgoing.pluginName = plugin.info.name;
                    pendingOutgoing.put(outgoing.token, outgoing);
                    scheduleOutgoingTimeout(outgoing, result.optLong("timeout", 15000));
                    return PENDING;
                }
                if (result.has("text")) {
                    current = result.optString("text", current);
                }
            } catch (Throwable e) {
                recordError(plugin.info.id, e);
            }
        }
        return current;
    }

    private static void scheduleOutgoingTimeout(Outgoing outgoing, long timeoutMs) {
        final long timeout = Math.max(1000, Math.min(60_000, timeoutMs));
        jsQueue.postRunnable(() -> {
            if (pendingOutgoing.remove(outgoing.token) == outgoing) {
                outgoingFailed(outgoing, AlkuGramLang.alkuL(outgoing.pluginName + " не ответил за " + (timeout / 1000) + " с. Текст возвращён в поле ввода.", outgoing.pluginName + " did not answer in " + (timeout / 1000) + " s. The text is back in the composer.", outgoing.pluginName + " 在 " + (timeout / 1000) + " 秒内没有回应。文字已回到输入框。", outgoing.pluginName + " لم يرد خلال " + (timeout / 1000) + " ث. عاد النص إلى حقل الكتابة."));
            }
        }, timeout);
    }

    /** On the JS queue: a pending handler settled. */
    private static void outgoingSettled(int token, JSONObject result) {
        final Outgoing outgoing = pendingOutgoing.remove(token);
        if (outgoing == null) {
            return;
        }
        if (result.optBoolean("cancel")) {
            return;
        }
        if (result.has("error")) {
            outgoingFailed(outgoing, AlkuGramLang.alkuL(outgoing.pluginName + ": ошибка — " + result.optString("error") + ". Текст возвращён в поле ввода.", outgoing.pluginName + ": error — " + result.optString("error") + ". The text is back in the composer.", outgoing.pluginName + "：错误 — " + result.optString("error") + "。文字已回到输入框。", outgoing.pluginName + ": خطأ — " + result.optString("error") + ". عاد النص إلى حقل الكتابة."));
            return;
        }
        final String text = runOutgoing(outgoing, result.optString("text", outgoing.original));
        if (text == null || text == PENDING) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            final String finalText = AlkuGramPython.processOutgoing(text, outgoing.chatId, outgoing.reply);
            if (!TextUtils.isEmpty(finalText)) {
                sendText(outgoing.chatId, finalText, outgoing.replyToId, outgoing.reply);
            }
        });
    }

    private static void outgoingFailed(Outgoing outgoing, String reason) {
        AndroidUtilities.runOnUIThread(() -> {
            setComposerText(outgoing.original, outgoing.chatId, true);
            toastText(reason);
        });
    }

    private static JSONObject messageObject(int account, MessageObject message) throws Exception {
        JSONObject object = new JSONObject();
        object.put("id", message.getId());
        long dialogId = message.getDialogId();
        object.put("chatId", dialogId);
        object.put("text", message.messageOwner.message == null ? "" : message.messageOwner.message);
        object.put("outgoing", message.isOutOwner());
        object.put("date", message.messageOwner.date);
        MessagesController controller = MessagesController.getInstance(account);
        if (dialogId > 0) {
            TLGen_User user = controller.getUser(dialogId);
            object.put("chatTitle", user == null ? "" : UserObject.getUserName(user));
            object.put("isPrivate", true);
        } else {
            TLGen_Chat chat = controller.getChat(-dialogId);
            object.put("chatTitle", chat == null ? "" : chat.title);
            object.put("isPrivate", false);
        }
        long fromId = message.getFromChatId();
        if (fromId != 0) {
            object.put("fromId", fromId);
            if (fromId > 0) {
                TLGen_User user = controller.getUser(fromId);
                if (user != null) {
                    object.put("fromName", UserObject.getUserName(user));
                }
            } else {
                TLGen_Chat chat = controller.getChat(-fromId);
                if (chat != null) {
                    object.put("fromName", chat.title);
                }
            }
        }
        return object;
    }

    /** New incoming messages (main thread): handed to every plugin's onIncoming. */
    public static void dispatchIncoming(int account, ArrayList<MessageObject> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        boolean any = false;
        synchronized (loaded) {
            for (Loaded plugin : loaded.values()) {
                any |= plugin.hasIncoming;
            }
        }
        if (!any) {
            return;
        }
        ArrayList<String> objects = new ArrayList<>();
        for (MessageObject message : messages) {
            if (message == null || message.isOutOwner() || message.messageOwner == null || message.getId() <= 0) {
                continue;
            }
            try {
                objects.add(messageObject(account, message).toString());
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        if (objects.isEmpty()) {
            return;
        }
        jsQueue.postRunnable(() -> {
            ArrayList<Loaded> plugins;
            synchronized (loaded) {
                plugins = new ArrayList<>(loaded.values());
            }
            for (Loaded plugin : plugins) {
                if (!plugin.hasIncoming) {
                    continue;
                }
                for (String object : objects) {
                    try {
                        plugin.js.evaluate("__alkuIncoming(" + object + ")");
                    } catch (Throwable e) {
                        recordError(plugin.info.id, e);
                    }
                }
            }
        });
    }

    public static final class Action {
        public final String title;
        final String pluginId;
        final int index;
        final AlkuGramPython.MenuItem pythonItem;

        Action(String title, String pluginId, int index) {
            this.title = title;
            this.pluginId = pluginId;
            this.index = index;
            this.pythonItem = null;
        }

        Action(AlkuGramPython.MenuItem item) {
            this.title = item.text;
            this.pluginId = null;
            this.index = 0;
            this.pythonItem = item;
        }

        public void run(int account, MessageObject message) {
            if (pythonItem != null) {
                pythonItem.run(account, message);
                return;
            }
            final String object;
            try {
                object = messageObject(account, message).toString();
            } catch (Exception e) {
                FileLog.e(e);
                return;
            }
            jsQueue.postRunnable(() -> {
                Loaded plugin = loaded.get(pluginId);
                if (plugin == null) {
                    return;
                }
                try {
                    plugin.js.evaluate("__alkuRunAction(" + index + ", " + object + ")");
                } catch (Throwable e) {
                    recordError(pluginId, e);
                }
            });
        }
    }

    /** Message context menu entries added by plugins. */
    public static ArrayList<Action> messageActions() {
        ArrayList<Action> result = new ArrayList<>();
        ArrayList<Loaded> plugins;
        synchronized (loaded) {
            plugins = new ArrayList<>(loaded.values());
        }
        Collections.sort(plugins, (a, b) -> a.info.id.compareTo(b.info.id));
        for (Loaded plugin : plugins) {
            for (int i = 0; i < plugin.actions.size(); i++) {
                result.add(new Action(plugin.actions.get(i), plugin.info.id, i));
            }
        }
        for (AlkuGramPython.MenuItem item : AlkuGramPython.messageActions()) {
            result.add(new Action(item));
        }
        return result;
    }

    // endregion

    // region Native actions

    private static JSONArray args(String json) {
        try {
            final Object value = new JSONArray("[" + (json == null || json.isEmpty() ? "null" : json) + "]").get(0);
            return value instanceof JSONArray ? (JSONArray) value : new JSONArray();
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    /** Runs {@code code} in plugin {@code id} on the JS queue, if it is still loaded. */
    private static void evaluateLater(String id, String code) {
        jsQueue.postRunnable(() -> {
            final Loaded plugin = loaded.get(id);
            if (plugin == null) {
                return;
            }
            try {
                plugin.js.evaluate(code, id + ".js", 10_000);
            } catch (Throwable e) {
                recordError(id, e);
            }
        });
    }

    private static String jsonValue(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return "null";
        }
        if (value instanceof String) {
            return JSONObject.quote((String) value);
        }
        return value.toString();
    }

    private static JSONObject storage(String id) {
        try {
            return new JSONObject(AlkuGramConfig.getPreferences().getString(STORAGE_PREFIX + id, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** A stored value as JSON text: values are kept as JSON strings, like on the old storage. */
    private static String storageGetJson(String id, String key) {
        final JSONObject storage = storage(id);
        if (!storage.has(key)) {
            return null;
        }
        final Object value = storage.opt(key);
        if (value instanceof String) {
            final String text = (String) value;
            try {
                new JSONArray("[" + text + "]");
                return text;
            } catch (Exception e) {
                return JSONObject.quote(text);
            }
        }
        return jsonValue(value);
    }

    private static void storageSetJson(String id, String key, String json) {
        try {
            final SharedPreferences preferences = AlkuGramConfig.getPreferences();
            final JSONObject storage = storage(id);
            if (json == null || json.equals("null")) {
                storage.remove(key);
            } else {
                storage.put(key, json);
            }
            preferences.edit().putString(STORAGE_PREFIX + id, storage.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // region Music player (AlkuGramPluginMusic)

    private static final Map<Integer, Utilities.Callback<Object>> playerInvokes = Collections.synchronizedMap(new java.util.HashMap<>());
    private static int playerInvokeCounter;

    static Object parsePlayerResult(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return new org.json.JSONTokener(text).nextValue();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Runs {@code __alkuPlayerInvoke} (the prelude) in the plugin's context, which calls the plugin's own function for
     * the player and settles its Promise. A function that never settles is given up on after 30 seconds.
     */
    static final AlkuGramPluginMusic.Runtime PLAYER_RUNTIME = (owner, payload, done) -> jsQueue.postRunnable(() -> {
        final Loaded plugin = loaded.get(owner);
        if (plugin == null) {
            if (done != null) {
                AndroidUtilities.runOnUIThread(() -> done.run(null));
            }
            return;
        }
        final int token = ++playerInvokeCounter;
        if (done != null) {
            playerInvokes.put(token, done);
            jsQueue.postRunnable(() -> {
                final Utilities.Callback<Object> pending = playerInvokes.remove(token);
                if (pending != null) {
                    final JSONObject timeout = new JSONObject();
                    try {
                        timeout.put("error", "timeout");
                    } catch (Exception ignore) {
                    }
                    AndroidUtilities.runOnUIThread(() -> pending.run(timeout));
                }
            }, 30_000);
        }
        try {
            plugin.js.evaluate("__alkuPlayerRun(" + JSONObject.quote(payload.toString()) + ", " + token + ")", owner + ".js", 10_000);
        } catch (Throwable e) {
            recordError(owner, e);
            final Utilities.Callback<Object> pending = playerInvokes.remove(token);
            if (pending != null) {
                AndroidUtilities.runOnUIThread(() -> pending.run(null));
            }
        }
    });

    // endregion

    /** Answers {@code __alkuHost(name, json)} calls of plugin {@code id}. Runs on the plugins' thread. */
    private static AlkuGramJs.Host createHost(String id) {
        return (name, json) -> {
            final JSONArray a = args(json);
            switch (name) {
                case "log":
                    FileLog.d("AlkuGramPlugins " + id + ": " + a.optString(0));
                    return null;
                case "sendMessage": {
                    final long chatId = (long) a.optDouble(0);
                    final String text = a.optString(1);
                    final int replyToId = (int) a.optDouble(2, 0);
                    AndroidUtilities.runOnUIThread(() -> sendText(chatId, text, replyToId));
                    return null;
                }
                case "react": {
                    final long chatId = (long) a.optDouble(0);
                    final int messageId = (int) a.optDouble(1);
                    final String emoji = a.optString(2);
                    AndroidUtilities.runOnUIThread(() -> {
                        final int account = UserConfig.selectedAccount;
                        final TLMethod_messages_sendReaction req = new TLMethod_messages_sendReaction();
                        req.peer = MessagesController.getInstance(account).getInputPeer(chatId);
                        req.msg_id = messageId;
                        if (!TextUtils.isEmpty(emoji)) {
                            final TLRPC.TL_reactionEmoji reaction = new TLRPC.TL_reactionEmoji();
                            reaction.emoticon = emoji;
                            req.reaction.add(reaction);
                            req.flags |= 1;
                        }
                        ConnectionsManager_send(account, req);
                    });
                    return null;
                }
                case "notify": {
                    final String title = a.optString(0), text = a.optString(1);
                    AndroidUtilities.runOnUIThread(() -> showNotification(title, text));
                    return null;
                }
                case "setKeepReply": {
                    final long chatId = a.optLong(0);
                    final boolean on = a.optBoolean(1, true);
                    setKeepReply(chatId, on);
                    return null;
                }
                case "toast": {
                    final String text = a.optString(0);
                    AndroidUtilities.runOnUIThread(() -> toastText(text));
                    return null;
                }
                case "copy": {
                    final String text = a.optString(0);
                    AndroidUtilities.runOnUIThread(() -> AndroidUtilities.addToClipboard(text));
                    return null;
                }
                case "nativeUI": {
                    final String command = a.optString(0);
                    final Object values = a.opt(2);
                    AlkuGramUIEffects.handle(command, a.optBoolean(1), values instanceof JSONObject ? (JSONObject) values : null, id);
                    return null;
                }
                case "keepAlive":
                    // AlkuGram.keepAlive(enabled, { always, limitMinutes }) (iOS): keeps the app running in the
                    // background through the AlkuGram background service while the plugin asks.
                    AlkuGramBackground.setPluginRequest(id, a.optBoolean(0) ? a.optBoolean(1) : null, (int) a.optDouble(2, 0));
                    return null;
                case "storageGet":
                    return storageGetJson(id, a.optString(0));
                case "storageSet":
                    storageSetJson(id, a.optString(0), jsonValue(a.opt(1)));
                    return null;
                case "settingsRegistered": {
                    final Loaded plugin = loaded.get(id);
                    if (plugin != null) {
                        plugin.hasSettings = true;
                    }
                    notifyUpdated();
                    return null;
                }
                case "setTimeout": {
                    final int timer = a.optInt(0);
                    final long delay = Math.max(0, (long) a.optDouble(1, 0));
                    jsQueue.postRunnable(() -> {
                        final Loaded plugin = loaded.get(id);
                        if (plugin == null) {
                            return;
                        }
                        try {
                            plugin.js.evaluate("__alkuTimer(" + timer + ")", id + ".js", 10_000);
                        } catch (Throwable e) {
                            recordError(id, e);
                        }
                    }, delay);
                    return null;
                }
                case "sendRequest": {
                    final int callback = a.optInt(0);
                    final Object body = a.opt(1) instanceof JSONObject ? a.opt(1) : new JSONObject();
                    AndroidUtilities.runOnUIThread(() -> AlkuGramPluginApi.invoke(UserConfig.selectedAccount, "js-" + id + "-" + callback + "-" + System.nanoTime(), body, (result, error) -> {
                        if (callback != 0) {
                            evaluateLater(id, "__alkuCall(" + callback + ", [" + jsonValue(result) + ", " + jsonValue(error) + "])");
                        }
                    }));
                    return null;
                }
                case "fetch": {
                    final int callback = a.optInt(0);
                    final JSONObject request = a.optJSONObject(1);
                    Utilities.externalNetworkQueue.postRunnable(() -> evaluateLater(id, "__alkuCall(" + callback + ", " + fetch(request) + ")"));
                    return null;
                }
                case "getInputText": {
                    final int callback = a.optInt(0);
                    AndroidUtilities.runOnUIThread(() -> {
                        final Composer composer = activeComposer();
                        final String text = composer == null ? "" : composer.get.run();
                        evaluateLater(id, "__alkuCall(" + callback + ", [" + JSONObject.quote(text) + ", " + (composer == null ? "null" : Long.toString(composer.chatId)) + "])");
                    });
                    return null;
                }
                case "setInputText": {
                    final String text = a.optString(0);
                    final Object chat = a.opt(1);
                    final Long chatId = chat instanceof Number ? ((Number) chat).longValue() : null;
                    AndroidUtilities.runOnUIThread(() -> setComposerText(text, chatId, false));
                    return null;
                }
                case "dialog": {
                    final int callback = a.optInt(0);
                    final String kind = a.optString(1), title = a.optString(2), text = a.optString(3);
                    final String initial = a.isNull(4) ? null : a.optString(4);
                    AndroidUtilities.runOnUIThread(() -> presentDialog(kind, title, text, initial, result -> evaluateLater(id, "__alkuCall(" + callback + ", [" + jsonValue(result) + "])")));
                    return null;
                }
                case "loom":
                    // AlkuGram.ui.openLoom / AlkuGram.settingsLoom (the prelude): screens written in Loom.
                    return handleLoom(id, a.optString(0), a.optJSONObject(1));
                case "openScreen": {
                    final String screen = a.optString(0);
                    final String title = a.isNull(1) ? null : a.optString(1);
                    AndroidUtilities.runOnUIThread(() -> {
                        final Loaded plugin = loaded.get(id);
                        final org.telegram.ui.ActionBar.BaseFragment fragment = LaunchActivity.getSafeLastFragment();
                        final org.telegram.ui.ActionBar.BaseFragment loom = "settings".equals(screen) ? loomSettingsScreen(id, title != null ? title : plugin != null ? plugin.info.name : "", null) : null;
                        if (fragment != null && loom != null) {
                            fragment.presentFragment(loom);
                        } else if (fragment != null) {
                            fragment.presentFragment(new org.telegram.ui.AlkuGram.AlkuGramPythonPluginSettingsActivity(title != null ? title : plugin != null ? plugin.info.name : "", screenSource(id, screen, null)));
                        }
                    });
                    return null;
                }
                case "outgoingDone": {
                    final int token = a.optInt(0);
                    final JSONObject result = a.optJSONObject(1);
                    jsQueue.postRunnable(() -> outgoingSettled(token, result == null ? new JSONObject() : result));
                    return null;
                }
                case "outgoingTimeout":
                    return null;
                case "player": {
                    // AlkuGram.player (the prelude): the music player API, shared with Python's alkugram_player.
                    final String command = a.optString(0);
                    if (!command.startsWith("player.")) {
                        return null;
                    }
                    JSONObject request;
                    try {
                        request = new JSONObject(a.optString(1, "{}"));
                    } catch (Exception e) {
                        request = new JSONObject();
                    }
                    return AlkuGramPluginMusic.handle(id, command, request);
                }
                case "playerDone": {
                    final Utilities.Callback<Object> done = playerInvokes.remove(a.optInt(0));
                    if (done != null) {
                        final Object value = parsePlayerResult(a.optString(1, ""));
                        AndroidUtilities.runOnUIThread(() -> done.run(value));
                    }
                    return null;
                }
                default:
                    FileLog.d("AlkuGramPlugins " + id + ": unknown call " + name);
                    return null;
            }
        };
    }

    /** {@code fetch} for plugins: the JSON arguments of the script's callback, (error, status, headers, body, url). */
    private static String fetch(JSONObject request) {
        java.net.HttpURLConnection connection = null;
        final JSONArray result = new JSONArray();
        try {
            final String url = request == null ? "" : request.optString("url");
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                result.put("Invalid URL: " + url);
                return result.toString();
            }
            final int timeout = (int) Math.max(1000, Math.min(60_000, request.isNull("timeout") ? 20_000 : request.optDouble("timeout", 20_000)));
            connection = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            connection.setConnectTimeout(timeout);
            connection.setReadTimeout(timeout);
            connection.setRequestMethod(request.optString("method", "GET").toUpperCase(Locale.ROOT));
            final JSONObject headers = request.optJSONObject("headers");
            if (headers != null) {
                for (java.util.Iterator<String> it = headers.keys(); it.hasNext(); ) {
                    final String key = it.next();
                    connection.setRequestProperty(key, String.valueOf(headers.opt(key)));
                }
            }
            final Object body = request.opt("body");
            if (body instanceof String) {
                connection.setDoOutput(true);
                try (java.io.OutputStream output = connection.getOutputStream()) {
                    output.write(((String) body).getBytes(StandardCharsets.UTF_8));
                }
            }
            final int status = connection.getResponseCode();
            final java.io.InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            if (stream != null) {
                try (java.io.InputStream input = stream) {
                    final byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) > 0) {
                        bytes.write(buffer, 0, read);
                        if (bytes.size() > 8 * 1024 * 1024) {
                            result.put("Response too large");
                            return result.toString();
                        }
                    }
                }
            }
            final JSONObject responseHeaders = new JSONObject();
            for (Map.Entry<String, java.util.List<String>> entry : connection.getHeaderFields().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isEmpty()) {
                    responseHeaders.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue().get(0));
                }
            }
            result.put(JSONObject.NULL);
            result.put(status);
            result.put(responseHeaders);
            result.put(bytes.toString("UTF-8"));
            result.put(connection.getURL().toString());
        } catch (Exception e) {
            final JSONArray error = new JSONArray();
            error.put(String.valueOf(e.getMessage()));
            return error.toString();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return result.toString();
    }

    // region Composer

    private static final class Composer {
        final java.lang.ref.WeakReference<Object> owner;
        final long chatId;
        final Utilities.Callback0Return<String> get;
        final Utilities.Callback<String> set;

        Composer(Object owner, long chatId, Utilities.Callback0Return<String> get, Utilities.Callback<String> set) {
            this.owner = new java.lang.ref.WeakReference<>(owner);
            this.chatId = chatId;
            this.get = get;
            this.set = set;
        }
    }

    private static Composer composer;

    /** The composer of the chat on screen, for getInputText / setInputText. Main thread. */
    public static void setActiveComposer(Object owner, long chatId, Utilities.Callback0Return<String> get, Utilities.Callback<String> set) {
        composer = new Composer(owner, chatId, get, set);
    }

    public static void clearActiveComposer(Object owner) {
        if (composer != null && composer.owner.get() == owner) {
            composer = null;
        }
    }

    private static Composer activeComposer() {
        if (composer != null && composer.owner.get() != null) {
            return composer;
        }
        if (loomCoveredComposer != null && loomCoveredComposer.owner.get() != null && loomCoveredScreen != null && org.telegram.ui.AlkuGram.AlkuGramLoom.isOpen(loomCoveredScreen)) {
            return loomCoveredComposer;
        }
        return null;
    }

    /** Main thread. With a chat id only that chat's composer changes; when it can't, the text goes to the clipboard. */
    private static void setComposerText(String text, Long chatId, boolean onlyIfEmpty) {
        final Composer target = activeComposer();
        if (target == null || chatId != null && target.chatId != chatId || onlyIfEmpty && !TextUtils.isEmpty(target.get.run())) {
            if (onlyIfEmpty) {
                AndroidUtilities.addToClipboard(text);
            }
            return;
        }
        target.set.run(text);
    }

    // endregion

    // region Screens and dialogs

    /** Whether a JavaScript plugin registered a settings page. */
    public static boolean hasSettings(String id) {
        final Loaded plugin = loaded.get(id);
        return plugin != null && (plugin.hasSettings || loomSettings.containsKey(id));
    }

    // region Loom screens

    /** Settings pages written in Loom ({@code AlkuGram.settingsLoom}), compiled when they were registered. */
    private static final Map<String, org.telegram.ui.AlkuGram.AlkuGramLoomScript.Program> loomSettings = Collections.synchronizedMap(new java.util.HashMap<>());
    private static final java.util.concurrent.atomic.AtomicInteger loomScreenCounter = new java.util.concurrent.atomic.AtomicInteger();
    /** The chat composer a Loom screen was opened over: the chat is paused, but setInputText still reaches it (iOS). */
    private static Composer loomCoveredComposer;
    private static String loomCoveredScreen;

    private static String loomReply(String key, Object value) {
        final JSONObject o = new JSONObject();
        try {
            o.put(key, value);
        } catch (Exception ignore) {
        }
        return o.toString();
    }

    /**
     * Plugins' thread. {@code open {source, title, state}} → {@code {id}} or {@code {error}}; {@code settings {source}};
     * {@code set {id, name, value}}; {@code close {id}}.
     */
    private static String handleLoom(String id, String command, JSONObject request) {
        final JSONObject req = request == null ? new JSONObject() : request;
        switch (command) {
            case "open":
            case "settings": {
                final org.telegram.ui.AlkuGram.AlkuGramLoomScript.Program program;
                try {
                    program = org.telegram.ui.AlkuGram.AlkuGramLoom.compile(req.optString("source"));
                } catch (Throwable e) {
                    return loomReply("error", String.valueOf(e.getMessage()));
                }
                if (command.equals("settings")) {
                    loomSettings.put(id, program);
                    notifyUpdated();
                    return "{}";
                }
                final String screenId = id + "#" + loomScreenCounter.incrementAndGet();
                final String title = req.isNull("title") ? null : req.optString("title", null);
                final Object state = org.telegram.ui.AlkuGram.AlkuGramLoomScript.fromJson(req.optJSONObject("state"));
                AndroidUtilities.runOnUIThread(() -> {
                    final org.telegram.ui.ActionBar.BaseFragment fragment = LaunchActivity.getSafeLastFragment();
                    if (fragment == null) {
                        return;
                    }
                    final Loaded plugin = loaded.get(id);
                    final String name = !TextUtils.isEmpty(title) ? title : plugin != null ? plugin.info.name : "";
                    final org.telegram.ui.AlkuGram.AlkuGramLoom.Screen screen = makeLoomScreen(id, screenId, name, program, state);
                    final Composer covered = activeComposer();
                    if (covered != null) {
                        loomCoveredComposer = covered;
                        loomCoveredScreen = screenId;
                    }
                    fragment.presentFragment(screen);
                });
                return loomReply("id", screenId);
            }
            case "set": {
                final String screenId = req.optString("id");
                final String name = req.optString("name");
                if (!screenId.startsWith(id + "#") || TextUtils.isEmpty(name)) {
                    return "{}";
                }
                final Object value = org.telegram.ui.AlkuGram.AlkuGramLoomScript.fromJson(req.opt("value"));
                AndroidUtilities.runOnUIThread(() -> org.telegram.ui.AlkuGram.AlkuGramLoom.set(screenId, name, value));
                return "{}";
            }
            case "close": {
                final String screenId = req.optString("id");
                if (screenId.startsWith(id + "#")) {
                    AndroidUtilities.runOnUIThread(() -> org.telegram.ui.AlkuGram.AlkuGramLoom.close(screenId));
                }
                return "{}";
            }
            default:
                return loomReply("error", "Unknown Loom command " + command);
        }
    }

    /**
     * Main thread. Events go to the plugin's {@code __alkuLoomEvent(screen, name, args)} (the prelude), if it is still
     * the same plugin instance that opened the screen.
     */
    @SuppressWarnings("unchecked")
    private static org.telegram.ui.AlkuGram.AlkuGramLoom.Screen makeLoomScreen(String id, String screenId, String title, org.telegram.ui.AlkuGram.AlkuGramLoomScript.Program program, Object state) {
        final Loaded instance = loaded.get(id);
        final Utilities.Callback2<String, java.util.List<Object>> deliver = (name, args) -> {
            final String json = org.telegram.ui.AlkuGram.AlkuGramLoomScript.toJson(args).toString();
            jsQueue.postRunnable(() -> {
                final Loaded plugin = loaded.get(id);
                if (plugin == null || plugin != instance) {
                    return;
                }
                try {
                    plugin.js.evaluate("__alkuLoomEvent(" + JSONObject.quote(screenId) + ", " + JSONObject.quote(name) + ", " + json + ")", id + ".js", 10_000);
                } catch (Throwable e) {
                    recordError(id, e);
                }
            });
        };
        return org.telegram.ui.AlkuGram.AlkuGramLoom.makeScreen(id, screenId, title, program, state instanceof Map ? (Map<String, Object>) state : null, deliver,
            () -> deliver.run("close", new ArrayList<>()));
    }

    /**
     * Main thread. The settings page a plugin wrote in Loom, or null when it has none. Its state comes from the plugin's
     * {@code state} option (an object or a function) at opening time.
     */
    public static org.telegram.ui.ActionBar.BaseFragment loomSettingsScreen(String id, String title, ArrayList<org.telegram.ui.AlkuGram.AlkuGramPythonPluginSettingsActivity.FooterAction> footer) {
        final org.telegram.ui.AlkuGram.AlkuGramLoomScript.Program program = loomSettings.get(id);
        if (program == null || loaded.get(id) == null) {
            return null;
        }
        final String raw = runSync(() -> {
            final Loaded plugin = loaded.get(id);
            return plugin == null ? null : plugin.js.evaluate("__alkuLoomSettingsState()", id + ".js", 5000);
        }, null);
        Object state = null;
        try {
            if (raw != null) {
                state = org.telegram.ui.AlkuGram.AlkuGramLoomScript.fromJson(new JSONObject(raw));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        final org.telegram.ui.AlkuGram.AlkuGramLoom.Screen screen = makeLoomScreen(id, id + "#settings", title, program, state);
        screen.setFooterActions(footer);
        return screen;
    }

    // endregion

    /** A settings page or menu of a JavaScript plugin, for the settings activity. */
    public static org.telegram.ui.AlkuGram.AlkuGramPythonPluginSettingsActivity.Source screenSource(String id, String screen, ArrayList<org.telegram.ui.AlkuGram.AlkuGramPythonPluginSettingsActivity.FooterAction> footer) {
        return new org.telegram.ui.AlkuGram.AlkuGramPythonPluginSettingsActivity.Source() {
            @Override
            public JSONArray rows() {
                final String raw = runSync(() -> {
                    final Loaded plugin = loaded.get(id);
                    return plugin == null ? null : plugin.js.evaluate("__alkuScreenRows(" + JSONObject.quote(screen) + ")", id + ".js", 5000);
                }, null);
                final JSONArray rows = new JSONArray();
                try {
                    final JSONArray list = raw == null ? new JSONArray() : new JSONArray(raw);
                    final JSONObject stored = storage(id);
                    for (int i = 0; i < list.length(); i++) {
                        final JSONObject row = list.optJSONObject(i);
                        if (row == null) {
                            continue;
                        }
                        final String key = row.optString("key", null);
                        if (key != null) {
                            final String value = storageGetJson(id, key);
                            if (value != null) {
                                row.put("value", new JSONArray("[" + value + "]").get(0));
                            } else if (row.has("default")) {
                                row.put("value", row.get("default"));
                            }
                        }
                        rows.put(row);
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
                return rows;
            }

            @Override
            public void setValue(String key, Object value) {
                storageSetJson(id, key, jsonValue(value));
                evaluateLater(id, "__alkuScreenChange(" + JSONObject.quote(screen) + ", " + JSONObject.quote(key) + ", " + jsonValue(value) + ")");
            }

            @Override
            public void click(int index) {
                evaluateLater(id, "__alkuScreenClick(" + JSONObject.quote(screen) + ", " + index + ")");
            }

            @Override
            public ArrayList<org.telegram.ui.AlkuGram.AlkuGramPythonPluginSettingsActivity.FooterAction> footerActions() {
                return footer;
            }
        };
    }

    /** Main thread. {@code kind}: alert, confirm (true / false), prompt (the text or null). */
    private static void presentDialog(String kind, String title, String text, String initial, Utilities.Callback<Object> completion) {
        final org.telegram.ui.ActionBar.BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getParentActivity() == null) {
            completion.run(null);
            return;
        }
        final Context context = fragment.getParentActivity();
        final boolean[] done = new boolean[1];
        final Utilities.Callback<Object> once = value -> {
            if (!done[0]) {
                done[0] = true;
                completion.run(value);
            }
        };
        final org.telegram.ui.ActionBar.AlertDialog.Builder builder = new org.telegram.ui.ActionBar.AlertDialog.Builder(context, fragment.getResourceProvider());
        if (!TextUtils.isEmpty(title)) {
            builder.setTitle(title);
        }
        org.telegram.ui.Components.EditTextBoldCursor field = null;
        if ("prompt".equals(kind)) {
            field = new org.telegram.ui.Components.EditTextBoldCursor(context);
            field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
            field.setTextColor(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_dialogTextBlack, fragment.getResourceProvider()));
            field.setText(initial == null ? "" : initial);
            field.setSelection(field.length());
            final android.widget.FrameLayout container = new android.widget.FrameLayout(context);
            container.addView(field, org.telegram.ui.Components.LayoutHelper.createFrame(org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT, android.view.Gravity.TOP, 24, 8, 24, 0));
            builder.setView(container);
        }
        if (!TextUtils.isEmpty(text)) {
            builder.setMessage(text);
        }
        final org.telegram.ui.Components.EditTextBoldCursor promptField = field;
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> once.run("prompt".equals(kind) ? (promptField == null ? "" : promptField.getText().toString()) : (Object) Boolean.TRUE));
        if (!"alert".equals(kind)) {
            builder.setNegativeButton(LocaleController.getString(R.string.Cancel), (d, w) -> once.run("confirm".equals(kind) ? (Object) Boolean.FALSE : null));
        }
        final org.telegram.ui.ActionBar.AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(d -> once.run("confirm".equals(kind) ? (Object) Boolean.FALSE : "alert".equals(kind) ? (Object) Boolean.TRUE : null));
        fragment.showDialog(dialog);
        if (promptField != null) {
            AndroidUtilities.runOnUIThread(() -> {
                promptField.requestFocus();
                AndroidUtilities.showKeyboard(promptField);
            }, 200);
        }
    }

    // endregion

    private static void sendText(long chatId, String text, int replyToId) {
        sendText(chatId, text, replyToId, null);
    }

    private static void sendText(long chatId, String text, int replyToId, MessageObject replyMessage) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        final int account = UserConfig.selectedAccount;
        MessageObject reply = replyMessage;
        if (reply == null && replyToId > 0) {
            final TLRPC.TL_message stub = new TLRPC.TL_message();
            stub.id = replyToId;
            stub.peer_id = MessagesController.getInstance(account).getPeer(chatId);
            stub.dialog_id = chatId;
            reply = new MessageObject(account, stub, false, false);
        }
        final SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(text, chatId);
        params.replyToMsg = reply;
        params.notify = true;
        SendMessagesHelper.getInstance(account).sendMessage(params);
    }

    private static void toastText(String text) {
        try {
            BulletinFactory.global().createSimpleBulletin(R.raw.info, text).show();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void ConnectionsManager_send(int account, TLMethod_messages_sendReaction req) {
        org.telegram.tgnet.ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response instanceof TLGen_Updates) {
                MessagesController.getInstance(account).processUpdates((TLGen_Updates) response, false);
            }
        });
    }

    private static int notificationCounter;

    private static void showNotification(String title, String text) {
        Context context = ApplicationLoader.applicationContext;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "Плагины AlkuGram", NotificationManager.IMPORTANCE_HIGH));
            }
        }
        android.content.Intent open = new android.content.Intent(context, LaunchActivity.class);
        open.setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.PendingIntent intent = android.app.PendingIntent.getActivity(context, 1, open, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(intent);
        try {
            NotificationManagerCompat.from(context).notify("alkugram-plugin", ++notificationCounter, builder.build());
        } catch (SecurityException ignore) {
        }
    }

    // endregion

    /** Examples shown on the plugins screen (identical to iOS alkuGramPluginExamples). */
    public static final String[][] EXAMPLES = {
        { "Исправление текста (.rdc)",
            "// @name Исправление текста\n" +
            "// @id text-fixer\n" +
            "// @version 1.0\n" +
            "// @description .rdc текст — отправляет текст во внешний API и подставляет исправленный вариант\n" +
            "// @author AlkuGram\n" +
            "\n" +
            "AlkuGram.settings([\n" +
            "  { type: \"header\", text: \"API\" },\n" +
            "  { type: \"input\", key: \"api_url\", text: \"Адрес API\", default: \"https://httpbin.org/post\" },\n" +
            "  { type: \"input\", key: \"api_key\", text: \"Ключ (если нужен)\", default: \"\" },\n" +
            "  { type: \"divider\", text: \"Плагин отправляет {\\\"text\\\": ...} POST-запросом и берёт поле text из ответа.\" }\n" +
            "]);\n" +
            "\n" +
            "AlkuGram.onOutgoing(async function (text) {\n" +
            "  if (!text.startsWith(\".rdc \")) return text;\n" +
            "  var source = text.slice(5);\n" +
            "  var headers = {};\n" +
            "  var key = AlkuGram.getSetting(\"api_key\", \"\");\n" +
            "  if (key) headers[\"Authorization\"] = \"Bearer \" + key;\n" +
            "  var response = await fetch(AlkuGram.getSetting(\"api_url\", \"https://httpbin.org/post\"), {\n" +
            "    method: \"POST\", headers: headers, body: { text: source }\n" +
            "  });\n" +
            "  if (!response.ok) throw new Error(\"HTTP \" + response.status);\n" +
            "  var data = await response.json();\n" +
            "  // httpbin echoes the request; a real API returns { text: \"...\" }.\n" +
            "  var fixed = data.text || (data.json && data.json.text);\n" +
            "  if (!fixed) throw new Error(\"в ответе нет text\");\n" +
            "  return fixed;\n" +
            "}, { timeout: 20000 });\n" },
        { "Команды",
            "// @name Команды\n" +
            "// @id commands\n" +
            "// @version 1.0\n" +
            "// @description .shrug, .calc 2+2, .upper текст, .rev текст в поле ввода\n" +
            "// @author AlkuGram\n" +
            "\n" +
            "AlkuGram.onOutgoing(function (text) {\n" +
            "  if (text === \".shrug\") return \"¯\\\\_(ツ)_/¯\";\n" +
            "  if (text.startsWith(\".calc \")) {\n" +
            "    var expr = text.slice(6);\n" +
            "    if (!/^[0-9+\\-*/(). ,%]+$/.test(expr)) return text;\n" +
            "    try { return expr + \" = \" + Function(\"return (\" + expr + \")\")(); } catch (e) { return text; }\n" +
            "  }\n" +
            "  if (text.startsWith(\".upper \")) return text.slice(7).toUpperCase();\n" +
            "  if (text.startsWith(\".rev \")) return text.slice(5).split(\"\").reverse().join(\"\");\n" +
            "  return text;\n" +
            "});\n" },
        { "Ключевые слова",
            "// @name Ключевые слова\n" +
            "// @id keywords\n" +
            "// @version 1.0\n" +
            "// @description Уведомление, если во входящем есть «срочно» или ваше имя; пункт «Сколько символов»\n" +
            "// @author AlkuGram\n" +
            "\n" +
            "var words = [\"срочно\", \"urgent\"];\n" +
            "\n" +
            "AlkuGram.onIncoming(function (m) {\n" +
            "  var text = (m.text || \"\").toLowerCase();\n" +
            "  for (var i = 0; i < words.length; i++) {\n" +
            "    if (text.indexOf(words[i]) !== -1) {\n" +
            "      AlkuGram.notify(\"⚡️ \" + (m.chatTitle || \"Сообщение\"), (m.fromName ? m.fromName + \": \" : \"\") + m.text);\n" +
            "      return;\n" +
            "    }\n" +
            "  }\n" +
            "});\n" +
            "\n" +
            "AlkuGram.addMessageAction(\"Сколько символов\", function (m) {\n" +
            "  var text = m.text || \"\";\n" +
            "  var words = text.trim() ? text.trim().split(/\\s+/).length : 0;\n" +
            "  AlkuGram.toast(text.length + \" символов, \" + words + \" слов\");\n" +
            "});\n" },
        { "exteraGram .plugin",
            "__id__ = \"alkugram_text_tools\"\n" +
            "__name__ = \"Text Tools (.plugin)\"\n" +
            "__description__ = \".up текст, .rev текст, .cancel; пункт «Посчитать слова»\"\n" +
            "__author__ = \"AlkuGram\"\n" +
            "__version__ = \"1.0.0\"\n" +
            "\n" +
            "import re\n" +
            "from base_plugin import BasePlugin, HookResult, HookStrategy, MenuItemData, MenuItemType\n" +
            "from ui.settings import Header, Switch, Input\n" +
            "from ui.bulletin import BulletinHelper\n" +
            "\n" +
            "class TextToolsPlugin(BasePlugin):\n" +
            "    def on_plugin_load(self):\n" +
            "        self.add_on_send_message_hook()\n" +
            "        self.add_menu_item(MenuItemData(menu_type=MenuItemType.MESSAGE_CONTEXT_MENU, text=\"Посчитать слова\", on_click=self.count_words))\n" +
            "\n" +
            "    def create_settings(self):\n" +
            "        return [\n" +
            "            Header(text=\"Команды\"),\n" +
            "            Switch(key=\"enabled\", text=\"Обрабатывать команды\", default=True),\n" +
            "            Input(key=\"prefix\", text=\"Префикс\", default=\".\"),\n" +
            "        ]\n" +
            "\n" +
            "    def count_words(self, context):\n" +
            "        text = context.get(\"message\").messageOwner.message\n" +
            "        BulletinHelper.show_info(str(len(re.findall(r\"\\w+\", text))) + \" слов\")\n" +
            "\n" +
            "    def on_send_message_hook(self, account, params):\n" +
            "        if not self.get_setting(\"enabled\", True) or not isinstance(params.message, str):\n" +
            "            return HookResult()\n" +
            "        prefix = self.get_setting(\"prefix\", \".\")\n" +
            "        text = params.message\n" +
            "        if text == prefix + \"cancel\":\n" +
            "            BulletinHelper.show_info(\"Отправка отменена плагином\")\n" +
            "            return HookResult(strategy=HookStrategy.CANCEL)\n" +
            "        if text.startswith(prefix + \"up \"):\n" +
            "            params.message = text[len(prefix) + 3:].upper()\n" +
            "        elif text.startswith(prefix + \"rev \"):\n" +
            "            params.message = text[len(prefix) + 4:][::-1]\n" +
            "        else:\n" +
            "            return HookResult()\n" +
            "        return HookResult(strategy=HookStrategy.MODIFY, params=params)\n" },
    };
}
