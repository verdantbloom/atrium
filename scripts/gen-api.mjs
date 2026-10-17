#!/usr/bin/env node
// Generates Atrium's typed client for Atrium API v1 from the server's OpenAPI document.
//
//   node scripts/gen-api.mjs                 regenerate from scripts/api/openapi.yaml (the vendored copy)
//   node scripts/gen-api.mjs --update        copy the server's spec/openapi.yaml into scripts/api/ first
//   node scripts/gen-api.mjs --check         fail if the generated files are stale (or, with --update, the copy)
//
// The server repo is $ATRIUM_SERVER_REPO (default /mnt/nebula/excal/dev0/atrium-server). Needs the `yaml` package
// from e2e/node_modules (cd e2e && npm ci).
//
// Output (package atrium.core.server; never edit by hand):
//   src/jsMain/kotlin/atrium/core/server/generated/Models*.kt     one @Serializable type per component schema
//   src/jsMain/kotlin/atrium/core/server/generated/Ops*.kt        one class per tag, one function per operation
//   src/jsMain/kotlin/atrium/core/server/generated/Server.kt      `Server.<tag>` entry points and the operation index
//   src/jsTest/kotlin/atrium/core/server/SpecOperations.kt         the spec's operations, for the coverage test
//
// Mapping rules are in CONVENTIONS.md §4 (“The API client”).
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { createRequire } from 'node:module';

const here = path.dirname(new URL(import.meta.url).pathname);
const repo = path.resolve(here, '..');
const require = createRequire(path.join(repo, 'e2e', 'x.js'));
const YAML = require('yaml');

const args = process.argv.slice(2);
const check = args.includes('--check');
const update = args.includes('--update');
const serverRepo = process.env.ATRIUM_SERVER_REPO || '/mnt/nebula/excal/dev0/atrium-server';
const vendored = path.join(here, 'api', 'openapi.yaml');
const outDir = path.join(repo, 'src/jsMain/kotlin/atrium/core/server/generated');
const testOut = path.join(repo, 'src/jsTest/kotlin/atrium/core/server/SpecOperations.kt');
const PKG = 'atrium.core.server';

if (update) {
  const src = path.join(serverRepo, 'spec', 'openapi.yaml');
  const text = fs.readFileSync(src, 'utf8');
  if (check) {
    if (!fs.existsSync(vendored) || fs.readFileSync(vendored, 'utf8') !== text) {
      console.error(`gen-api: scripts/api/openapi.yaml differs from ${src}; run node scripts/gen-api.mjs --update`);
      process.exit(1);
    }
  } else {
    fs.mkdirSync(path.dirname(vendored), { recursive: true });
    fs.writeFileSync(vendored, text);
  }
}
const specText = fs.readFileSync(vendored, 'utf8');
const specHash = crypto.createHash('sha256').update(specText).digest('hex').slice(0, 16);
const doc = YAML.parse(specText);
const S = doc.components.schemas;

// ---------------------------------------------------------------------------------------------------- naming

const KEYWORDS = new Set([
  'as', 'break', 'class', 'continue', 'do', 'else', 'false', 'for', 'fun', 'if', 'in', 'interface', 'is', 'null',
  'object', 'package', 'return', 'super', 'this', 'throw', 'true', 'try', 'typealias', 'typeof', 'val', 'var',
  'when', 'while', 'dynamic',
]);
const RESERVED_TYPES = new Set(['String', 'Int', 'Long', 'Double', 'Boolean', 'List', 'Map', 'Unit', 'Any', 'Nothing',
  'JsonObject', 'JsonElement', 'Result', 'Pair', 'Server', 'Http', 'Page', 'Error', 'Exception', 'Json', 'Set']);

const words = (s) => String(s).replace(/([a-z0-9])([A-Z])/g, '$1 $2').split(/[^A-Za-z0-9]+/).filter(Boolean);
const pascal = (s) => words(s).map((w) => w[0].toUpperCase() + w.slice(1)).join('') || 'X';
const camel = (s) => { const p = pascal(s); return p[0].toLowerCase() + p.slice(1); };
function propName(json) {
  let n = /^[a-z][A-Za-z0-9]*$/.test(json) ? json : camel(json);
  if (/^[0-9]/.test(n)) n = 'n' + n;
  if (KEYWORDS.has(n)) n = n + 'Value';
  return n;
}
function typeName(n) {
  let t = pascal(n);
  if (RESERVED_TYPES.has(t)) t = t + 'Schema';
  return t;
}
function enumConst(v) {
  let s = String(v);
  let prefix = '';
  if (s.startsWith('-')) { prefix = 'Desc'; s = s.slice(1); }
  let n = prefix + pascal(s);
  if (/^[0-9]/.test(n)) n = 'V' + n;
  if (n === 'Entries' || n === 'Companion') n = n + 'Value';
  return n;
}
const kstr = (s) => '"' + String(s).replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\$/g, '\\$').replace(/\n/g, '\\n') + '"';
function kdoc(text, indent = '') {
  if (!text) return '';
  const clean = String(text).replace(/\*\//g, '*&#47;').replace(/\/\*/g, '/&#42;').trim();
  if (!clean) return '';
  const lines = clean.split('\n').map((l) => l.trimEnd());
  if (lines.length === 1) return `${indent}/** ${lines[0]} */\n`;
  return `${indent}/**\n${lines.map((l) => (l ? `${indent} * ${l}` : `${indent} *`)).join('\n')}\n${indent} */\n`;
}
const firstPara = (t) => (t ? String(t).split(/\n\s*\n/)[0].replace(/\s*\n\s*/g, ' ').trim() : '');

// ---------------------------------------------------------------------------------------------------- schemas

const refName = (ref) => ref.split('/').pop();
const deref = (s) => (s && s.$ref ? S[refName(s.$ref)] : s);
const isNullSchema = (s) => s && (s.type === 'null' || (Array.isArray(s.type) && s.type.length === 1 && s.type[0] === 'null'));
const types = (s) => (Array.isArray(s.type) ? s.type : s.type ? [s.type] : []);

/** A single `$ref` wrapped in allOf (used to attach a description). */
function unwrap(s) {
  if (s && s.allOf && s.allOf.length === 1 && !s.properties) return { ...s.allOf[0], description: s.description ?? s.allOf[0].description };
  return s;
}

/** Kinds of named schemas: alias (primitive), enum, object, sealed, nullableRef, json. */
const kinds = {};
function schemaKind(name) {
  if (kinds[name]) return kinds[name];
  const s = unwrap(S[name]);
  let k;
  if (s.$ref) k = 'alias-ref';
  else if (s.oneOf && s.discriminator) k = 'sealed';
  else if (s.oneOf && s.oneOf.length === 2 && s.oneOf.some(isNullSchema)) k = 'nullable-ref';
  else if (s.oneOf || s.anyOf) k = 'json';
  else if (s.enum && types(s).filter((t) => t !== 'null').every((t) => t === 'string')) k = 'enum';
  else if (s.allOf) k = 'object';
  else if (types(s).includes('object') || s.properties) k = s.properties || s.allOf ? 'object' : 'json-object';
  else if (types(s).includes('array')) k = 'alias';
  else k = 'alias';
  kinds[name] = k;
  return k;
}

/** Sealed bases of each variant schema name. */
const sealedOf = {};
const sealedInfo = {};
for (const name of Object.keys(S)) {
  if (schemaKind(name) !== 'sealed') continue;
  const s = S[name];
  const prop = s.discriminator.propertyName;
  const mapping = Object.entries(s.discriminator.mapping || {}).map(([v, ref]) => [v, refName(ref)]);
  sealedInfo[name] = { prop, mapping };
  for (const [, variant] of mapping) (sealedOf[variant] ||= []).push(name);
}

/** Flattened properties and required list of an object schema (allOf merged). */
function objectShape(s, seen = new Set()) {
  s = unwrap(s);
  if (s.$ref) {
    const n = refName(s.$ref);
    if (seen.has(n)) return { props: {}, required: [] };
    seen.add(n);
    return objectShape(S[n], seen);
  }
  let props = {};
  let required = [];
  for (const part of s.allOf || []) {
    const sh = objectShape(part, seen);
    props = { ...props, ...sh.props };
    required = [...required, ...sh.required];
  }
  props = { ...props, ...(s.properties || {}) };
  required = [...new Set([...required, ...(s.required || [])])];
  return { props, required, additional: s.additionalProperties };
}

// Every generated class, keyed by Kotlin name.
const classes = new Map(); // name -> {kind, code}
const aliases = new Map();
const inlineNames = new Set();
const inlineCache = new Map();

function uniqueInline(base) {
  let n = typeName(base);
  if (!S[n] && !inlineNames.has(n)) { inlineNames.add(n); return n; }
  for (let i = 2; ; i++) {
    const c = `${n}${i}`;
    if (!S[c] && !inlineNames.has(c)) { inlineNames.add(c); return c; }
  }
}

/**
 * The Kotlin type of a schema use. Returns {t, nullable}. [ctx] names inline classes.
 */
function kt(s0, ctx) {
  if (!s0 || Object.keys(s0).filter((k) => !['description', 'readOnly', 'writeOnly', 'default', 'examples', 'example', 'deprecated', 'title'].includes(k)).length === 0) {
    return { t: 'JsonElement', nullable: true };
  }
  const s = unwrap(s0);
  if (s.$ref) {
    const n = refName(s.$ref);
    const k = schemaKind(n);
    if (k === 'nullable-ref') {
      const inner = S[n].oneOf.find((x) => !isNullSchema(x));
      return { ...kt(inner, ctx), nullable: true };
    }
    if (k === 'enum') return { t: typeName(n), nullable: types(unwrap(S[n])).includes('null') || unwrap(S[n]).enum.includes(null), named: n };
    if (k === 'alias') return { t: typeName(n), nullable: kt(unwrap(S[n]), typeName(n)).nullable, named: n };
    if (k === 'alias-ref') return { ...kt(unwrap(S[n]), typeName(n)), t: typeName(n), named: n };
    return { t: typeName(n), nullable: false, named: n };
  }
  if (s.oneOf || s.anyOf) {
    const alts = s.oneOf || s.anyOf;
    const nonNull = alts.filter((x) => !isNullSchema(x));
    const hasNull = nonNull.length !== alts.length;
    if (nonNull.length === 1) return { ...kt(nonNull[0], ctx), nullable: hasNull || kt(nonNull[0], ctx).nullable };
    if (nonNull.every((x) => x.$ref && ['object', 'json-object'].includes(schemaKind(refName(x.$ref))))) return { t: 'JsonObject', nullable: hasNull };
    return { t: 'JsonElement', nullable: true };
  }
  if (!s.type && s.const !== undefined) return { t: typeof s.const === 'string' ? 'String' : typeof s.const === 'boolean' ? 'Boolean' : Number.isInteger(s.const) ? 'Int' : 'Double', nullable: false };
  if (!s.type && s.enum) return { t: s.enum.every((v) => typeof v === 'string' || v === null) ? 'String' : 'JsonElement', nullable: s.enum.includes(null) };
  const ts = types(s);
  const nullable = ts.includes('null');
  const base = ts.filter((t) => t !== 'null');
  if (base.length > 1) return { t: 'JsonElement', nullable: true };
  const t = base[0] || (s.properties || s.allOf ? 'object' : s.items ? 'array' : undefined);
  switch (t) {
    case 'string':
      return { t: 'String', nullable };
    case 'integer':
      return { t: s.format === 'int64' ? 'Long' : 'Int', nullable };
    case 'number':
      return { t: 'Double', nullable };
    case 'boolean':
      return { t: 'Boolean', nullable };
    case 'array': {
      const item = kt(s.items || {}, ctx + 'Item');
      return { t: `List<${item.t}${item.nullable && item.t !== 'JsonElement' ? '?' : ''}>`, nullable };
    }
    case 'object': {
      if (s.properties || s.allOf) {
        if (inlineCache.has(s)) return { t: inlineCache.get(s), nullable };
        const name = uniqueInline(ctx);
        inlineCache.set(s, name);
        emitObject(name, s, null);
        return { t: name, nullable };
      }
      if (s.additionalProperties && s.additionalProperties !== true && Object.keys(s.additionalProperties).length) {
        const v = kt(s.additionalProperties, ctx + 'Value');
        return { t: `Map<String, ${v.t}${v.nullable && v.t !== 'JsonElement' ? '?' : ''}>`, nullable };
      }
      return { t: 'JsonObject', nullable };
    }
    default:
      return { t: 'JsonElement', nullable: true };
  }
}

function fieldDecl(jsonName, schema, required, ctxClass, opts = {}) {
  const p = unwrap(schema);
  const name = propName(jsonName);
  const ty = opts.constValue !== undefined ? { t: 'String', nullable: false } : kt(p, ctxClass + pascal(jsonName));
  const nullable = opts.constValue !== undefined ? false : ty.nullable || !required;
  const tStr = ty.t === 'JsonElement' ? 'JsonElement' + (nullable ? '?' : '') : ty.t + (nullable ? '?' : '');
  const ann = [];
  if (name !== jsonName) ann.push(`@SerialName(${kstr(jsonName)})`);
  let def = '';
  if (opts.constValue !== undefined) {
    ann.push('@EncodeDefault');
    def = ` = ${kstr(opts.constValue)}`;
  } else if (!required) def = ' = null';
  const doc = firstPara(p.description || schema.description);
  return {
    name,
    jsonName,
    type: tStr,
    code: `${doc ? kdoc(doc, '    ') : ''}    ${ann.length ? ann.join(' ') + ' ' : ''}${opts.override ? 'override ' : ''}val ${name}: ${tStr}${def},\n`,
    plainType: ty.t,
    nullable,
  };
}

function constOf(schema) {
  const s = unwrap(schema);
  if (!s) return undefined;
  if (s.const !== undefined) return s.const;
  if (s.enum && s.enum.length === 1) return s.enum[0];
  return undefined;
}

function emitObject(name, s, schemaName) {
  if (classes.has(name)) return;
  classes.set(name, { kind: 'pending' });
  const { props, required, additional } = objectShape(s);
  const bases = schemaName ? sealedOf[schemaName] || [] : [];
  const overrides = new Set();
  const discr = {};
  for (const b of bases) {
    const info = sealedInfo[b];
    for (const c of commonMembers(b)) overrides.add(c);
    const entry = info.mapping.find(([, v]) => v === schemaName);
    if (entry) discr[info.prop] = entry[0];
  }
  const fields = [];
  // Lists: `{items, nextCursor}` (README §6) implement CursorPage, bounded `{items}` lists ItemList.
  let listIface = null;
  const itemsSchema = props.items && unwrap(props.items);
  if (itemsSchema && types(itemsSchema).includes('array') && required.includes('items')) {
    const itemT = kt(itemsSchema.items || {}, name + 'Item').t;
    if (props.nextCursor && required.includes('nextCursor')) listIface = `CursorPage<${itemT}>`;
    else listIface = `ItemList<${itemT}>`;
    overrides.add('items');
    if (listIface.startsWith('CursorPage')) overrides.add('nextCursor');
  }
  for (const [json, ps] of Object.entries(props)) {
    const c = discr[json] !== undefined ? discr[json] : undefined;
    fields.push(fieldDecl(json, ps, required.includes(json), name, { override: overrides.has(json), constValue: c }));
  }
  let code = kdoc(firstPara(s.description) || (schemaName ? '' : ''));
  code += '@Serializable\n';
  const supers = [...bases.map(typeName), ...(listIface ? [listIface] : [])];
  const sup = supers.length ? ` : ${supers.join(', ')}` : '';
  if (fields.length === 0) {
    const free = additional === true || additional === undefined;
    code += free && !schemaName ? '' : '';
    code += `class ${name}${sup}\n`;
  } else {
    code += `data class ${name}(\n${fields.map((f) => f.code).join('')})${sup}\n`;
  }
  classes.set(name, { kind: 'class', code, fields });
}

const commonCache = {};
/** Properties every variant of a sealed schema has with the same simple type (String, Int, Boolean, nullable or not). */
function commonMembers(base) {
  if (commonCache[base]) return commonCache[base];
  const info = sealedInfo[base];
  let common = null;
  for (const [, v] of info.mapping) {
    const { props, required } = objectShape(S[v]);
    const here = {};
    for (const [json, ps] of Object.entries(props)) {
      const ty = kt(unwrap(ps), 'X');
      if (!['String', 'Int', 'Boolean', 'Long', 'Double'].includes(ty.t) && !(ty.named && schemaKind(ty.named) === 'alias' && ['String', 'Int'].includes(aliasTarget(ty.named)))) continue;
      const nullable = ty.nullable || !required.includes(json);
      here[json] = ty.t + (nullable ? '?' : '');
    }
    if (common === null) common = here;
    else for (const k of Object.keys(common)) if (common[k] !== here[k]) delete common[k];
  }
  commonCache[base] = Object.keys(common || {});
  commonCache[base + ':types'] = common || {};
  return commonCache[base];
}
function aliasTarget(n) {
  const s = unwrap(S[n]);
  if (s.$ref) return aliasTarget(refName(s.$ref));
  return kt(s, n).t;
}

function emitSealed(name) {
  const info = sealedInfo[name];
  const members = commonMembers(name);
  const mtypes = commonCache[name + ':types'];
  const t = typeName(name);
  let code = kdoc(firstPara(S[name].description));
  code += `@Serializable(with = ${t}Serializer::class)\nsealed interface ${t} {\n`;
  for (const m of members) code += `    val ${propName(m)}: ${mtypes[m]}\n`;
  code += '}\n\n';
  code += `/** A \`${t}\` whose \`${info.prop}\` this client does not know (README §4: ignore or show as "other"). */\n`;
  code += `class ${t}Unknown(\n    val raw: JsonObject,\n) : ${t} {\n`;
  for (const m of members) {
    const ty = mtypes[m];
    const base = ty.replace('?', '');
    const fn = { String: 'rawString', Int: 'rawInt', Long: 'rawLong', Double: 'rawDouble', Boolean: 'rawBoolean' }[aliasTarget2(base)];
    const nul = ty.endsWith('?');
    code += `    override val ${propName(m)}: ${ty} get() = ${fn}(raw, ${kstr(m)})${nul ? '' : ` ?: ${{ String: '""', Int: '0', Long: '0L', Double: '0.0', Boolean: 'false' }[aliasTarget2(base)]}`}\n`;
  }
  code += `\n    override fun equals(other: Any?): Boolean = other is ${t}Unknown && other.raw == raw\n\n    override fun hashCode(): Int = raw.hashCode()\n}\n\n`;
  code += `internal object ${t}Serializer : KSerializer<${t}> {\n`;
  code += `    override val descriptor: SerialDescriptor = JsonObject.serializer().descriptor\n\n`;
  code += `    override fun deserialize(decoder: Decoder): ${t} {\n`;
  code += `        val input = decoder as JsonDecoder\n        val element = input.decodeJsonElement().jsonObject\n`;
  code += `        return when (rawString(element, ${kstr(info.prop)})) {\n`;
  for (const [v, variant] of info.mapping) code += `            ${kstr(v)} -> input.json.decodeFromJsonElement(${typeName(variant)}.serializer(), element)\n`;
  code += `            else -> ${t}Unknown(element)\n        }\n    }\n\n`;
  code += `    override fun serialize(\n        encoder: Encoder,\n        value: ${t},\n    ) {\n        when (value) {\n`;
  const variants = [...new Set(info.mapping.map(([, v]) => v))];
  for (const variant of variants) code += `            is ${typeName(variant)} -> encoder.encodeSerializableValue(${typeName(variant)}.serializer(), value)\n`;
  code += `            is ${t}Unknown -> encoder.encodeSerializableValue(JsonObject.serializer(), value.raw)\n        }\n    }\n}\n`;
  classes.set(t, { kind: 'sealed', code });
}
function aliasTarget2(t) {
  if (['String', 'Int', 'Long', 'Double', 'Boolean'].includes(t)) return t;
  const n = Object.keys(S).find((k) => typeName(k) === t);
  return n ? aliasTarget(n) : 'String';
}

function emitEnum(name) {
  const s = unwrap(S[name]);
  const t = typeName(name);
  const values = s.enum.filter((v) => v !== null);
  let code = kdoc([firstPara(s.description), `Values: ${values.map((v) => `\`${v}\``).join(', ')}. Unknown values are kept as they are.`].filter(Boolean).join('\n\n'));
  code += `@Serializable\nvalue class ${t}(\n    val value: String,\n) {\n    override fun toString(): String = value\n\n    companion object {\n`;
  const used = new Set();
  for (const v of values) {
    let c = enumConst(v);
    while (used.has(c)) c += '_';
    used.add(c);
    code += `        val ${c}: ${t} = ${t}(${kstr(v)})\n`;
  }
  code += `\n        val entries: List<${t}> = listOf(${[...used].join(', ')})\n    }\n}\n`;
  classes.set(t, { kind: 'enum', code });
}

// Schemas that extend others (allOf) last, so inline types are named after the base (Message.arena: MessageArena).
const order = Object.keys(S).sort((a, b) => (S[a].allOf ? 1 : 0) - (S[b].allOf ? 1 : 0));
for (const name of order) {
  const k = schemaKind(name);
  const s = unwrap(S[name]);
  const t = typeName(name);
  if (k === 'sealed') emitSealed(name);
  else if (k === 'enum') emitEnum(name);
  else if (k === 'object') emitObject(t, S[name], name);
  else if (k === 'nullable-ref') {
    /* used inline as T? */
  } else if (k === 'alias-ref') {
    aliases.set(t, { target: typeName(refName(s.$ref)), doc: firstPara(s.description) });
  } else {
    const ty = kt(s, t);
    aliases.set(t, { target: ty.t, doc: firstPara(s.description) });
  }
}

// ---------------------------------------------------------------------------------------------------- operations

const P = (p) => (p.$ref ? doc.components.parameters[refName(p.$ref)] : p);
const R = (r) => (r.$ref ? doc.components.responses[refName(r.$ref)] : r);
const ops = [];
for (const [p, item] of Object.entries(doc.paths)) {
  for (const [method, op] of Object.entries(item)) {
    if (!op || typeof op !== 'object' || !op.operationId) continue;
    ops.push({ path: p, method: method.toUpperCase(), op, params: [...(item.parameters || []), ...(op.parameters || [])].map(P) });
  }
}

const JSONCT = (ct) => ct === 'application/json' || /\+json$/.test(ct);
function responseInfo(op) {
  const ok = Object.entries(op.responses || {}).filter(([s]) => s.startsWith('2'));
  const redirect = Object.keys(op.responses || {}).some((s) => s.startsWith('3'));
  const out = [];
  for (const [status, r0] of ok) {
    const r = R(r0);
    const content = r.content || {};
    const cts = Object.keys(content);
    out.push({ status, cts, content });
  }
  return { ok: out, redirect };
}

const opsByTag = {};
const index = [];
const unknownShapes = [];

function paramDecls(o) {
  const decl = [];
  const pathParams = o.params.filter((p) => p.in === 'path');
  const query = o.params.filter((p) => p.in === 'query');
  const headers = o.params.filter((p) => p.in === 'header' && p.name !== 'Sec-WebSocket-Protocol');
  for (const p of pathParams) decl.push({ kind: 'path', json: p.name, name: propName(p.name), type: kt(p.schema, 'P').t === 'Int' ? 'Int' : 'String', required: true, doc: firstPara(p.description) });
  for (const p of query) {
    const sch = unwrap(p.schema || {});
    let ty = kt(sch, pascal(o.op.operationId) + pascal(p.name)).t;
    if (ty === 'JsonElement' || ty === 'JsonObject') ty = 'String';
    const c = constOf(sch);
    decl.push({ kind: 'query', json: p.name, name: propName(p.name), type: ty, required: !!p.required, constValue: c, doc: firstPara(p.description) });
  }
  for (const h of headers) {
    const map = {
      'Idempotency-Key': { name: 'idempotencyKey', type: 'String?', def: 'Idempotency.newKey()' },
      'If-Match': { name: 'ifMatch', type: 'Int?', def: 'null' },
      'If-None-Match': { name: 'ifNoneMatch', type: 'String?', def: 'null' },
      Range: { name: 'range', type: 'String?', def: 'null' },
      'If-Range': { name: 'ifRange', type: 'String?', def: 'null' },
      'Last-Event-ID': { name: 'lastEventId', type: 'Int?', def: 'null' },
      'Atrium-Chat-Id': { name: 'usageChatId', type: 'String?', def: 'null' },
      'Atrium-Message-Id': { name: 'usageMessageId', type: 'String?', def: 'null' },
    }[h.name];
    if (!map) throw new Error(`unknown header ${h.name} in ${o.op.operationId}`);
    decl.push({ kind: 'header', json: h.name, ...map, required: false });
  }
  return decl;
}

function genOp(o) {
  const { op, method } = o;
  const id = op.operationId;
  const tag = op.tags[0];
  const decls = paramDecls(o);
  const resp = responseInfo(op);
  const rb = op.requestBody;
  const sig = [];
  const body = [];
  const docLines = [firstPara(op.summary)];
  if (op.description) docLines.push('', firstPara(op.description));
  docLines.push('', `\`${method} ${o.path}\`${op['x-permission'] ? ` · permission: ${op['x-permission'].map((x) => `\`${x}\``).join(', ')}` : ''}`);

  for (const d of decls.filter((d) => d.kind === 'path')) sig.push(`        ${d.name}: ${d.type},`);

  // Request body
  let bodyExpr = 'null';
  let bodyKind = null;
  let progress = false;
  if (rb) {
    const cts = Object.keys(rb.content);
    const ct = cts.find(JSONCT) && !cts.includes('multipart/form-data') ? cts.find(JSONCT) : cts[0];
    const sch = rb.content[ct].schema || {};
    if (JSONCT(ct)) {
      const ty = kt(sch, pascal(id) + 'Body');
      const t = ty.t;
      bodyKind = 'json';
      const req = rb.required !== false;
      sig.push(`        body: ${t}${req ? '' : '? = null'},`);
      const ser = serializerExpr(t);
      bodyExpr = req ? `Http.jsonBody(${ser}, body${method === 'PATCH' ? ', clear' : ''}${ct !== 'application/json' ? `, contentType = ${kstr(ct)}` : ''})` : `body?.let { Http.jsonBody(${ser}, it${method === 'PATCH' ? ', clear' : ''}) }`;
      if (method === 'PATCH') sig.push('        clear: Set<String> = emptySet(),');
    } else if (ct === 'multipart/form-data') {
      bodyKind = 'multipart';
      progress = true;
      const shape = objectShape(sch.$ref ? S[refName(sch.$ref)] : sch);
      const parts = [];
      for (const [json, ps] of Object.entries(shape.props)) {
        const p = unwrap(ps);
        const req = shape.required.includes(json);
        const isFile = p.format === 'binary';
        let t = isFile ? 'Blob' : kt(p, pascal(id) + pascal(json)).t;
        if (!isFile && !['String', 'Int', 'Long', 'Double', 'Boolean'].includes(t) && schemaKind(Object.keys(S).find((k) => typeName(k) === t) || '') !== 'enum') t = 'String';
        sig.push(`        ${propName(json)}: ${t}${req ? '' : '? = null'},`);
        if (isFile) sig.push(`        ${propName(json)}Name: String? = null,`);
        parts.push(isFile ? `${kstr(json)} to Http.FilePart(${propName(json)}, ${propName(json)}Name)` : `${kstr(json)} to ${propName(json)}`);
      }
      bodyExpr = `Http.multipart(${parts.join(', ')})`;
    } else if (ct === 'application/octet-stream') {
      bodyKind = 'bytes';
      sig.push('        body: Blob,');
      bodyExpr = 'Http.RequestBody.Raw(body, "application/octet-stream")';
    } else if (ct === 'application/x-www-form-urlencoded') {
      bodyKind = 'form';
      sig.push('        body: Map<String, String>,');
      bodyExpr = 'Http.urlEncoded(body)';
    } else if (ct === 'application/x-ndjson') {
      sig.push('        body: String,');
      bodyExpr = 'Http.RequestBody.Text(body, "application/x-ndjson")';
    } else throw new Error(`unsupported request content ${ct} in ${id}`);
  }

  for (const d of decls.filter((d) => d.kind === 'query')) {
    if (d.required && d.constValue === undefined) sig.push(`        ${d.name}: ${d.type},`);
  }
  for (const d of decls.filter((d) => d.kind === 'query')) {
    if (d.required && d.constValue !== undefined) sig.push(`        ${d.name}: ${d.type} = ${typeof d.constValue === 'string' ? kstr(d.constValue) : d.constValue},`);
    else if (!d.required) sig.push(`        ${d.name}: ${d.type}? = null,`);
  }
  for (const d of decls.filter((d) => d.kind === 'header')) sig.push(`        ${d.name}: ${d.type} = ${d.def},`);
  if (progress) sig.push('        onProgress: ((Http.Progress) -> Unit)? = null,');
  sig.push('        opts: RequestOptions? = null,');

  const pathExpr = '"' + o.path.replace(/\$/g, '\\$').replace(/\{([^}]+)\}/g, (_, n) => `\${Http.seg(${propName(n)})}`) + '"';
  const query = decls.filter((d) => d.kind === 'query').map((d) => `${kstr(d.json)} to ${d.name}`);
  const headers = decls.filter((d) => d.kind === 'header').map((d) => `${kstr(d.json)} to ${d.name === 'ifMatch' ? 'ifMatch?.let { "\\"$it\\"" }' : d.name === 'lastEventId' ? 'lastEventId?.toString()' : d.name}`);
  const call = (fn, lead = []) => {
    const a = [...lead, `method = ${kstr(method)}`, `path = ${pathExpr}`];
    if (query.length) a.push(`query = listOf(${query.join(', ')})`);
    if (headers.length) a.push(`headers = listOf(${headers.join(', ')})`);
    if (bodyExpr !== 'null') a.push(`body = ${bodyExpr}`);
    if (progress) a.push('onProgress = onProgress');
    a.push('opts = opts');
    return `Http.${fn}(\n            ${a.join(',\n            ')},\n        )`;
  };

  // Response
  const ok = resp.ok;
  const jsonOk = ok.filter((r) => r.cts.some(JSONCT));
  const sseOk = ok.filter((r) => r.cts.includes('text/event-stream'));
  const otherOk = ok.filter((r) => r.cts.length && !r.cts.some(JSONCT) && !r.cts.includes('text/event-stream'));
  const emptyOk = ok.filter((r) => r.cts.length === 0);
  const fns = [];
  const docText = kdoc(docLines.join('\n'), '    ');
  const sigText = sig.join('\n');
  const isWs = id === 'openRealtime';

  if (isWs) {
    fns.push(`${docText}    fun ${id}(): BrowserWebSocket = Http.openWebSocket(${pathExpr}, "atrium.v1")\n`);
  } else if (ok.length === 0 && resp.redirect) {
    // Browser navigations (OAuth): the function returns the URL to open.
    const qs = sig.filter((l) => !l.includes('opts:'));
    fns.push(`${docText}    fun ${id}(\n${qs.join('\n')}\n    ): String = Http.url(${pathExpr}, ${query.length ? `listOf(${query.join(', ')})` : 'emptyList()'})\n`);
  } else if (jsonOk.length) {
    const schemas = jsonOk.map((r) => {
      const ct = r.cts.find(JSONCT);
      return kt(r.content[ct].schema || {}, pascal(id) + 'Response').t;
    });
    const distinct = [...new Set(schemas)];
    let ret;
    let lead;
    let fn;
    if (distinct.length === 1 && emptyOk.length === 0) {
      ret = distinct[0];
      fn = 'json';
      lead = [`serializer = ${serializerExpr(ret)}`];
    } else if (distinct.length === 1 && emptyOk.length) {
      ret = distinct[0] + '?';
      fn = 'jsonOrNull';
      lead = [`serializer = ${serializerExpr(distinct[0])}`];
    } else if (distinct.length === 2) {
      ret = `OkOrAccepted<${distinct[0]}, ${distinct[1]}>`;
      fn = 'okOrAccepted';
      lead = [`ok = ${serializerExpr(distinct[0])}`, `accepted = ${serializerExpr(distinct[1])}`, `acceptedStatus = ${jsonOk[1].status}`];
    } else throw new Error(`responses of ${id}`);
    const accept = jsonOk[0].cts.find(JSONCT);
    if (accept !== 'application/json') lead.push(`accept = ${kstr(accept)}`);
    fns.push(`${docText}    suspend fun ${id}(\n${sigText}\n    ): ${ret} =\n        ${call(fn, lead)}\n`);
    if (sseOk.length) {
      fns.push(`${kdoc(`${firstPara(op.summary)}, answered as an event stream (\`Accept: text/event-stream\`; streaming.md).`, '    ')}    suspend fun ${id}Stream(\n${sigText}\n    ): SseResponse =\n        ${call('stream')}\n`);
    }
    if (otherOk.length) unknownShapes.push(id + ' (json+other)');
  } else if (sseOk.length) {
    fns.push(`${docText}    suspend fun ${id}(\n${sigText}\n    ): SseResponse =\n        ${call('stream')}\n`);
  } else if (otherOk.length) {
    const accept = [...new Set(otherOk.flatMap((r) => r.cts))].join(', ');
    fns.push(`${docText}    suspend fun ${id}(\n${sigText}\n    ): BinaryResponse =\n        ${call('binary', [`accept = ${kstr(accept)}`])}\n`);
    if (method === 'GET') {
      const qs = sig.filter((l) => !l.includes('opts:') && !l.includes('ifNoneMatch') && !l.includes('range:') && !l.includes('ifRange'));
      fns.push(`${kdoc(`The URL of \`${id}\` (for \`<img src>\`, downloads and links; the session cookie authenticates it).`, '    ')}    fun ${id}Url(\n${qs.join('\n')}\n    ): String = Http.url(${pathExpr}, ${query.length ? `listOf(${query.join(', ')})` : 'emptyList()'})\n`);
    }
  } else {
    fns.push(`${docText}    suspend fun ${id}(\n${sigText}\n    ) {\n        ${call('unit')}\n    }\n`);
  }
  (opsByTag[tag] ||= []).push(fns.join('\n'));
  index.push({ id, method, path: o.path, tag });
}

function serializerExpr(t) {
  if (t === 'JsonElement') return 'JsonElement.serializer()';
  if (t === 'JsonObject') return 'JsonObject.serializer()';
  const list = /^List<(.+)>$/.exec(t);
  if (list) {
    const inner = list[1];
    const nn = inner.endsWith('?') && inner !== 'JsonElement?';
    return `ListSerializer(${serializerExpr(inner.replace(/\?$/, ''))}${nn ? '.nullable' : ''})`;
  }
  const map = /^Map<String, (.+)>$/.exec(t);
  if (map) return `MapSerializer(String.serializer(), ${serializerExpr(map[1].replace(/\?$/, ''))}${map[1].endsWith('?') ? '.nullable' : ''})`;
  if (['String', 'Int', 'Long', 'Double', 'Boolean'].includes(t)) return `${t}.serializer()`;
  const alias = aliases.get(t);
  if (alias) return serializerExpr(alias.target.replace(/\?$/, ''));
  return `${t}.serializer()`;
}

for (const o of ops) genOp(o);

// ---------------------------------------------------------------------------------------------------- output

const HEADER = `// GENERATED by scripts/gen-api.mjs from scripts/api/openapi.yaml (sha256 ${specHash}). Do not edit by hand.\n`;
const IMPORTS_MODELS = [
  'kotlinx.serialization.EncodeDefault',
  'kotlinx.serialization.KSerializer',
  'kotlinx.serialization.SerialName',
  'kotlinx.serialization.Serializable',
  'kotlinx.serialization.descriptors.SerialDescriptor',
  'kotlinx.serialization.encoding.Decoder',
  'kotlinx.serialization.encoding.Encoder',
  'kotlinx.serialization.json.JsonDecoder',
  'kotlinx.serialization.json.JsonElement',
  'kotlinx.serialization.json.JsonObject',
  'kotlinx.serialization.json.jsonObject',
];

function usedImports(code, all) {
  return all.filter((imp) => {
    const simple = imp.split('.').pop();
    if (/^[a-z]/.test(simple)) return new RegExp(`\\.${simple}([^A-Za-z0-9_]|$)`, 'm').test(code);
    return new RegExp(`(^|[^A-Za-z0-9_.])${simple.replace(/\$/g, '\\$')}([^A-Za-z0-9_]|$)`, 'm').test(code.replace(/^import .*$/gm, ''));
  });
}

function writeFile(file, body, imports) {
  const used = usedImports(body, imports).sort();
  const text = `${HEADER}@file:Suppress("ktlint", "unused", "PropertyName", "ClassName", "FunctionName", "RedundantVisibilityModifier")\n\npackage ${PKG}\n\n${used.map((i) => `import ${i}`).join('\n')}${used.length ? '\n\n' : ''}${body}`;
  outputs.set(file, text.replace(/\n{3,}/g, '\n\n').replace(/\n*$/, '\n'));
}
const outputs = new Map();

// Models, alphabetically in chunks so no file is huge.
const names = [...classes.keys()].sort();
const chunks = {};
for (const n of names) {
  const c = classes.get(n);
  if (c.kind === 'pending') throw new Error(`unfinished class ${n}`);
  const letter = n[0].toUpperCase();
  const key = letter <= 'B' ? 'AB' : letter <= 'C' ? 'C' : letter <= 'F' ? 'DF' : letter <= 'K' ? 'GK' : letter <= 'M' ? 'LM' : letter <= 'P' ? 'NP' : letter <= 'R' ? 'QR' : letter <= 'S' ? 'S' : 'TZ';
  (chunks[key] ||= []).push(c.code);
}
for (const [k, list] of Object.entries(chunks)) writeFile(path.join(outDir, `Models${k}.kt`), list.join('\n'), IMPORTS_MODELS);
let aliasCode = '';
for (const [n, a] of [...aliases.entries()].sort()) aliasCode += `${a.doc ? kdoc(a.doc) : ''}typealias ${n} = ${a.target}\n\n`;
writeFile(path.join(outDir, 'Aliases.kt'), aliasCode, IMPORTS_MODELS);

const IMPORTS_OPS = [
  'kotlinx.serialization.builtins.ListSerializer',
  'kotlinx.serialization.builtins.MapSerializer',
  'kotlinx.serialization.builtins.nullable',
  'kotlinx.serialization.builtins.serializer',
  'kotlinx.serialization.json.JsonElement',
  'kotlinx.serialization.json.JsonObject',
  'web.blob.Blob',
  'atrium.core.js.BrowserWebSocket',
];
const tags = Object.keys(opsByTag).sort();
for (const tag of tags) {
  const cls = `${pascal(tag)}Operations`;
  const tagDoc = (doc.tags || []).find((t) => t.name === tag)?.description;
  const body = `${kdoc(`Operations of the \`${tag}\` area. Use through [Server.${camel(tag)}].\n\n${firstPara(tagDoc)}`)}class ${cls} internal constructor() {\n${opsByTag[tag].join('\n')}}\n`;
  writeFile(path.join(outDir, `Ops${pascal(tag)}.kt`), body, IMPORTS_OPS);
}
let server = kdoc('Atrium API v1: one property per area of `openapi.yaml`, one function per operation (named by its `operationId`).\n\nExample: `Server.chats.listChats(limit = 20)`, `Server.auth.getMe()`. Errors are [ApiProblem]s.');
server += `object Server {\n    /** sha256 prefix of the OpenAPI document this client was generated from. */\n    const val SPEC_HASH: String = ${kstr(specHash)}\n\n    /** \`info.version\` of that document. */\n    const val SPEC_VERSION: String = ${kstr(doc.info.version)}\n\n`;
for (const tag of tags) server += `    val ${camel(tag)}: ${pascal(tag)}Operations = ${pascal(tag)}Operations()\n`;
server += '}\n\n';
writeFile(path.join(outDir, 'Server.kt'), server, []);

let test = `${HEADER}@file:Suppress("ktlint")\n\npackage ${PKG}\n\n/** The operations of scripts/api/openapi.yaml: (operationId, method, path). */\nval specOperations: List<Triple<String, String, String>> =\n    listOf(\n`;
for (const e of index) test += `        Triple(${kstr(e.id)}, ${kstr(e.method)}, ${kstr(e.path)}),\n`;
test += '    )\n\n';
// The index lives in the tests: referencing every function from production code would keep them all in the bundle.
let server2 = '';
server2 += kdoc('Every operation of the spec: id, method, path template, area, and a reference to its function (proof it exists).');
server2 += 'object OperationIndex {\n    class Entry(\n        val operationId: String,\n        val method: String,\n        val path: String,\n        val tag: String,\n        val function: Any,\n    )\n\n    val entries: List<Entry> =\n        listOf(\n';
for (const e of index) server2 += `            Entry(${kstr(e.id)}, ${kstr(e.method)}, ${kstr(e.path)}, ${kstr(e.tag)}, Server.${camel(e.tag)}::${e.id}),\n`;
server2 += '        )\n}\n';
test += server2;
outputs.set(testOut, test);

// Write or check.
let stale = [];
const existing = fs.existsSync(outDir) ? fs.readdirSync(outDir).map((f) => path.join(outDir, f)) : [];
for (const f of existing) if (!outputs.has(f)) stale.push(path.relative(repo, f) + ' (extra)');
for (const [f, text] of outputs) {
  const cur = fs.existsSync(f) ? fs.readFileSync(f, 'utf8') : null;
  if (cur !== text) stale.push(path.relative(repo, f));
}
if (check) {
  if (stale.length) {
    console.error(`gen-api: generated client is stale (run node scripts/gen-api.mjs):\n  ${stale.join('\n  ')}`);
    process.exit(1);
  }
  console.error(`gen-api: up to date (${index.length} operations, ${classes.size} types, spec ${specHash})`);
} else {
  fs.mkdirSync(outDir, { recursive: true });
  fs.mkdirSync(path.dirname(testOut), { recursive: true });
  for (const f of existing) if (!outputs.has(f)) fs.rmSync(f);
  for (const [f, text] of outputs) fs.writeFileSync(f, text);
  console.error(`gen-api: ${index.length} operations, ${classes.size} types, ${aliases.size} aliases (spec ${specHash})${unknownShapes.length ? `; notes: ${unknownShapes.join(', ')}` : ''}`);
}
