import test from 'node:test';
import assert from 'node:assert/strict';
import {
  classifyFile,
  formatBytes,
  formatDurationMs,
  isEditableText,
  normalizeEndpoint,
  parseCsvRows,
  parsePairingInput,
} from '../src/utils/format.ts';

test('formatBytes formats sizes cleanly', () => {
  assert.equal(formatBytes(0), '0 B');
  assert.equal(formatBytes(512), '512 B');
  assert.equal(formatBytes(1024 * 1024), '1.00 MB');
});

test('formatDurationMs formats mm:ss and hh:mm:ss', () => {
  assert.equal(formatDurationMs(65_000), '01:05');
  assert.equal(formatDurationMs(3_661_000), '1:01:01');
});

test('classifyFile and isEditableText route media and documents accurately', () => {
  assert.equal(classifyFile('movie.mkv'), 'video');
  assert.equal(classifyFile('song.flac'), 'audio');
  assert.equal(classifyFile('notes.md'), 'text');
  assert.equal(classifyFile('data.csv'), 'csv');
  assert.equal(classifyFile('config.json'), 'json');
  assert.equal(classifyFile('archive.zip'), 'zip');
  assert.equal(classifyFile('report.pdf'), 'pdf');
  assert.equal(isEditableText('notes.md'), true);
  assert.equal(isEditableText('movie.mkv'), false);
});

test('parseCsvRows handles quoted commas', () => {
  const rows = parseCsvRows('name,note\n"Alice, B",ok');
  assert.equal(rows.length, 2);
  assert.deepEqual(rows[1], ['Alice, B', 'ok']);
});

test('parsePairingInput parses QR URIs, JSON, and direct URLs', () => {
  assert.equal(normalizeEndpoint('192.168.1.50:8443/'), 'http://192.168.1.50:8443');
  const qr = parsePairingInput('pocketnode://pair?server=http://192.168.1.50:8443&token=abc123');
  assert.equal(qr?.endpoint, 'http://192.168.1.50:8443');
  assert.equal(qr?.pairToken, 'abc123');
});
