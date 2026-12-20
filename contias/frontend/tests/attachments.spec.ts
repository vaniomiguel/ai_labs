import { test, expect, type APIRequestContext } from '@playwright/test';
import { createHash } from 'node:crypto';

const invoices = '/api/invoices';
const fields = {
  issueDate: '2026-10-10', issuer: 'Teste de formatos', description: 'Exemplo',
  total: '12.30', extractText: 'Parcial', categories: ['622']
};

function parts(buffer: Buffer, format: string, edit = false) {
  const values = edit ? { ...fields, fileAction: 'REPLACE' } : fields;
  return {
    invoice: { name: 'data.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(values)) },
    file: { name: 'teste.' + format, mimeType: 'image/' + format, buffer }
  };
}

async function verifyBytes(request: APIRequestContext, url: string, bytes: Buffer) {
  const download = await request.get(url + '/file');
  expect(download.status()).toBe(200);
  const digest = (data: Buffer) => createHash('sha256').update(data).digest('hex');
  expect(digest(await download.body())).toBe(digest(bytes));
}

test('round trip and replace original images without conversion', async ({ request, page }) => {
  const image = async (type: string) => {
    const data = await page.evaluate(format => {
      const canvas = document.createElement('canvas');
      return canvas.toDataURL('image/' + format).split(',')[1];
    }, type);
    return Buffer.from(data, 'base64');
  };
  const original = await image('webp');
  const response = await request.post(invoices + '/upload', { multipart: parts(original, 'webp') });
  expect(response.status()).toBe(201);
  const url = invoices + '/' + (await response.json()).id;
  try {
    await verifyBytes(request, url, original);
    for (const format of ['jpeg', 'png']) {
      const bytes = await image(format);
      const replacement = await request.put(url, { multipart: parts(bytes, format, true) });
      expect(replacement.status()).toBe(204);
      await verifyBytes(request, url, bytes);
    }
  } finally {
    await request.delete(url);
  }
});

test('accept the configured limit and reject one byte over', async ({ request }) => {
  const limit = (await (await request.get('/api/categories')).json()).maxFileBytes;
  const bytes = Buffer.alloc(limit + 1);
  Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=', 'base64').copy(bytes);
  const max = bytes.subarray(0, limit);
  const response = await request.post(invoices + '/upload', { multipart: parts(max, 'png') });
  expect(response.status()).toBe(201);
  const url = invoices + '/' + (await response.json()).id;
  try {
    const oversized = await request.put(url, { multipart: parts(bytes, 'png', true) });
    expect(oversized.status()).toBe(413);
    await verifyBytes(request, url, max);
  } finally {
    await request.delete(url);
  }
});
