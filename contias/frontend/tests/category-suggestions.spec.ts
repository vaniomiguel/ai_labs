import { expect, test, type Page } from '@playwright/test';

const endpoint = '**/api/invoices/category-suggestions';
const text = 'Eletricidade, água, papel';
const matches = { '6241': 'Eletricidade', '6243': 'água' };
const alternatives = { '6233': 'papel' };

async function openDraft(page: Page, categories: string[] = []) {
  await page.route('**/api/invoices/123', route => route.fulfill({ json: {
    id: 123, status: 'TO_REVIEW', issuer: 'Loja', issueDate: '2026-02-19', total: '12.30',
    description: 'Luz', extractText: text, categories, suggestions: alternatives, file: { filename: 'fatura.pdf' }
  } }));
  await page.route('**/api/invoices/123/extract', route => route.fulfill({ json: { text } }));
  await page.goto('/#/faturas/123/editar');
  await expect(page.getByText('«papel»')).toBeVisible();
}

async function extract(page: Page, accept = true) {
  const handled = page.waitForEvent('dialog').then(dialog => accept ? dialog.accept() : dialog.dismiss());
  await Promise.all([handled, page.getByRole('button', { name: 'Extrair texto' }).click()]);
}

test('alternatives need review and accepted text fills multiple categories', async ({ page }) => {
  let calls = 0;
  await page.route(endpoint, route => {
    calls++;
    expect(route.request().postDataJSON()).toEqual({ text });
    return route.fulfill({ json: { matches, alternatives } });
  });
  await openDraft(page);
  const save = page.getByRole('button', { name: 'Guardar fatura' });
  await expect(save).toBeDisabled();
  await extract(page, false);
  await expect(page.getByRole('button', { name: 'Extrair texto' })).toBeEnabled();
  await extract(page);
  await expect(page.locator('.chips button')).toHaveCount(2);
  expect(calls).toBe(1);
  await page.getByRole('button', { name: /Adicionar 6233/ }).click();
  await expect(page.locator('.chips button')).toHaveCount(3);
  await expect(save).toBeEnabled();
  await expect(page.getByLabel('Nome do emitente')).toHaveValue('Loja');
});

test('manual selections survive classification and child suggestions replace parents', async ({ page }) => {
  await page.route(endpoint, route => route.fulfill({ json: { matches, alternatives } }));
  await openDraft(page, ['624']);
  await extract(page);
  const add = page.getByRole('button', { name: /Adicionar 6241/ });
  await expect(add).toBeVisible();
  await expect(page.locator('.chips button')).toHaveText([/624 ·/]);
  await add.click();
  await expect(page.locator('.chips button')).toHaveText([/6241 ·/]);
  await page.getByLabel('Texto extraído').fill('Corrigido');
  await expect(page.getByText('«papel»')).toHaveCount(0);
});

test('editing text cancels classification and a failed retry leaves text editable', async ({ page }) => {
  await page.route(endpoint, () => {});
  await openDraft(page);
  const cancelled = page.waitForEvent('requestfailed', r => r.url().endsWith('/category-suggestions'));
  await extract(page);
  await expect(page.getByText('A identificar categorias…')).toBeVisible();
  await page.getByLabel('Texto extraído').clear();
  await cancelled;
  await page.route(endpoint, route => route.fulfill({ status: 500 }));
  await page.getByText('Extrair texto').click();
  await expect(page.getByText(/Não foi possível sugerir/)).toBeVisible();
  await expect(page.getByLabel('Texto extraído')).toHaveValue(text);
  await expect(page.locator('.chips button')).toHaveCount(0);
});

test('a late match never replaces a selection made while waiting', async ({ page }) => {
  const ready = Promise.withResolvers<void>();
  await page.route(endpoint, async route => {
    await ready.promise;
    await route.fulfill({ json: { matches, alternatives } });
  });
  await openDraft(page);
  await extract(page);
  await expect(page.getByText('A identificar categorias…')).toBeVisible();
  await page.getByRole('searchbox').fill('6242');
  await page.getByLabel('6242 · Combustíveis').check();
  ready.resolve();
  await expect(page.getByRole('button', { name: /Adicionar 6241/ })).toBeVisible();
  await expect(page.locator('.chips button')).toHaveText([/6242 ·/]);
});
