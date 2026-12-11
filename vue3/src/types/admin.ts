import type { DictValue, Id } from '../types';
export type Entity = Record<string, unknown>;
export type Query = Record<string, unknown> & { pageNum: number; pageSize: number };
export interface TreeNode extends Entity { id: Id; label: string; children?: TreeNode[]; disabled?: boolean; labelKey?: string; }
export interface AdminReply { code: number; msg?: string; data?: unknown; rows?: Entity[]; total?: number; roles?: Entity[]; posts?: Entity[]; user?: Entity; roleIds?: Id[]; postIds?: Id[]; checkedKeys?: Id[]; menus?: TreeNode[]; depts?: TreeNode[]; }
export interface Choice { label: string; value: string | number | boolean; disabled?: boolean; labelKey?: string; }
export interface Field { key: string; label: string; rawLabel?: boolean; storage?: 'comma'; valueType?: 'number'|'string'; minimum?: number; maximum?: number; fileLimit?: number; fileSize?: number; kind?: 'text'|'textarea'|'number'|'select'|'password'|'tree'|'rich'|'date'|'dateRange'|'image'|'upload'; required?: boolean; min?: number; max?: number; dict?: string; choices?: Choice[]; multiple?: boolean; readonly?: boolean; hidden?: (form: Entity) => boolean; validate?: (value: unknown, form: Entity) => boolean; }
export interface Column { key: string; label: string; rawLabel?: boolean; dict?: string; kind?: 'image'; width?: number; hidden?: boolean; sortable?: boolean; }
export type Dictionary = Record<string, DictValue[]>;
export function text(value: unknown): string { return value === null || value === undefined ? '' : String(value); }
export function identifier(value: unknown): Id { if (typeof value !== 'string' && typeof value !== 'number') throw Error('Invalid identifier'); return value; }
export function entity(value: unknown): Entity { return typeof value === 'object' && value !== null && !Array.isArray(value) ? value as Entity : {}; }
export function entities(value: unknown): Entity[] { return Array.isArray(value) ? value.map(entity) : []; }
export function ids(value: unknown): Id[] { return Array.isArray(value) ? value.filter((id):id is Id => typeof id==='string'||typeof id==='number') : []; }
export function at(row: Entity, key: string): unknown { return key.split('.').reduce<unknown>((current,part) => entity(current)[part],row); }
