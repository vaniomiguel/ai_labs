import { expect, test, type Page } from '@playwright/test';

const png = {
  name: 'fatura.png', mimeType: 'image/png',
  buffer: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=', 'base64')
};

async function fillInvoice(page: Page, issuer: string) {
  await page.getByLabel('Nome do emitente').fill(issuer);
  await page.getByLabel('Data de emissão').fill('2040-01-19');
  await page.getByLabel('Valor total').fill('123,45');
  await page.getByLabel('Descrição').fill('Consumo mensal');
  await page.getByText('62 · Fornecimentos e serviços externos', { exact: true }).click();
  const parent = page.getByLabel('624 · Energia e fluidos');
  await parent.check();
  await page.getByLabel('6241 · Eletricidade').check();
  await expect(parent).not.toBeChecked();
  await expect(parent).toBeDisabled();
  await page.getByLabel('6243 · Água').check();
}

async function submitInvoice(page: Page, issuer: string, action: 'Guardar' | 'Aceitar') {
  await page.getByRole('button', { name: action }).click();
  await expect(page.getByRole('heading', { name: issuer })).toBeVisible();
  await expect(page.getByText('19/01/2040')).toBeVisible();
  await expect(page.getByRole('heading', { name: /123,45/ })).toBeVisible();
}

async function confirmDeletion(page: Page, issuer: string) {
  await page.getByRole('button', { name: 'Eliminar' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByText('Cancelar').click();
  await expect(dialog).toBeHidden();
  await page.getByRole('button', { name: 'Eliminar' }).click();
  await dialog.getByText('Eliminar', { exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Faturas', exact: true })).toBeVisible();
  await expect(page.getByText(issuer)).toHaveCount(0);
}

test('only highlights fields after leaving them and requires a category to accept', async ({ page }) => {
  await page.goto('/#/registar');
  const submit = page.getByRole('button', { name: 'Aceitar' });
  const issuer = page.getByLabel('Nome do emitente');
  const issuerError = page.getByText('Indique o nome do emitente.');
  await expect(submit).toBeDisabled();
  await issuer.focus();
  await expect(issuerError).toBeHidden();
  await issuer.press('Tab');
  await expect(issuerError).toBeVisible();
  await issuer.fill('Loja');
  await expect(issuerError).toBeHidden();
  await page.getByLabel('Data de emissão').fill('2040-01-19');
  await page.getByLabel('Valor total').fill('123,45');
  await page.getByLabel('Descrição').fill('Consumo mensal');

  const search = page.getByRole('searchbox');
  const water = page.getByLabel('6243 · Água');
  const categoryError = page.getByText('Selecione pelo menos uma categoria válida.');
  await search.fill('agua');
  await water.focus();
  await expect(categoryError).toBeHidden();
  await expect(submit).toBeDisabled();
  await issuer.focus();
  await expect(categoryError).toBeVisible();
  await water.check();
  await expect(categoryError).toBeHidden();
  await expect(submit).toBeEnabled();
  await water.uncheck();
  await expect(submit).toBeDisabled();
});

test('saves incomplete and complete reviews until accepting the latest edits', async ({ page }) => {
  const issuer = 'Revisão ' + Date.now();
  const save = page.getByRole('button', { name: 'Guardar' });
  const accept = page.getByRole('button', { name: 'Aceitar' });
  await page.goto('/#/registar');
  await expect(save).toBeDisabled();
  await page.getByLabel('Nome do emitente').fill(issuer);
  await expect(accept).toBeDisabled();
  await page.getByLabel('Valor total').fill('0');
  await expect(save).toBeDisabled();
  await page.getByLabel('Valor total').clear();
  await save.click();
  await expect(page.getByText('Por rever')).toBeVisible();
  await page.getByText('Voltar às faturas').click();
  await page.getByText('Pendentes', { exact: true }).click();
  const row = page.locator('.row').filter({ hasText: issuer });
  await row.click();
  await page.getByText('Rever fatura').click();
  await fillInvoice(page, issuer);
  await expect(accept).toBeEnabled();
  await page.getByLabel('Nome do emitente').press('Enter');
  await expect(page.getByText('Por rever')).toBeVisible();
  await page.getByText('Rever fatura').click();
  await page.getByLabel('Valor total').fill('74,10');
  await accept.click();
  await expect(page.getByText('Aceite')).toBeVisible();
  await expect(page.getByRole('heading', { name: /74,10/ })).toBeVisible();
  await page.getByText('Editar fatura').click();
  await expect(accept).toHaveCount(0);
  await page.getByLabel('Data de emissão').clear();
  await expect(save).toBeDisabled();
  await page.getByLabel('Data de emissão').fill('2040-01-20');
  await save.click();
  await expect(page.getByText('20/01/2040')).toBeVisible();
  await page.getByText('Voltar às faturas').click();
  await page.getByText('Pendentes', { exact: true }).click();
  await expect(page.locator('.ledger')).toBeVisible();
  await expect(row).toHaveCount(0);
  await page.getByText('Todas', { exact: true }).click();
  await expect(row).toContainText('Aceite');
  await row.click();
  await confirmDeletion(page, issuer);
});

test('manual entry permits an attachment without text', async ({ page }) => {
  const issuer = 'Teste manual ' + Date.now();
  await page.goto('/');
  await page.getByText('Registar fatura').click();
  await fillInvoice(page, issuer);
  await page.getByLabel('Identificação fiscal').fill('IE00123A');
  await page.locator('[type=file]').setInputFiles(png);
  await submitInvoice(page, issuer, 'Aceitar');
  await page.getByText('Voltar às faturas').click();
  const row = page.locator('.row').filter({ hasText: issuer });
  await expect(row).toContainText('Aceite');
  await expect(row.locator('.saved')).toContainText(/\d{2}\/\d{2}\/\d{4} \d{2}:\d{2}/);
  await row.click();
  await page.reload();
  await expect(page.getByText('IE00123A')).toBeVisible();
  await confirmDeletion(page, issuer);
});

test('upload can be cancelled before entering invoice details', async ({ page }) => {
  await page.goto('/#/carregar');
  const dialog = page.getByRole('dialog', { name: 'Ficheiro da fatura' });
  await dialog.getByText('Cancelar').click();
  await page.getByText('Carregar fatura').click();
  await expect(dialog).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.getByRole('heading', { name: 'Faturas', exact: true })).toBeVisible();
});

test('upload requires a file but allows missing text after OCR fails', async ({ page }) => {
  const issuer = 'Teste upload ' + Date.now();
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await page.getByText('Carregar fatura').click();
  const dialog = page.getByRole('dialog', { name: 'Ficheiro da fatura' });
  await expect(dialog).toBeVisible();
  await expect(page.getByLabel('Nome do emitente')).toHaveCount(0);
  const chooser = page.waitForEvent('filechooser');
  await dialog.getByText('Selecionar ficheiro').click();
  await (await chooser).setFiles({ ...png, name: 'fatura.txt' });
  await expect(dialog.getByRole('alert')).toBeVisible();
  const name = issuer + '.png';
  await page.locator('[type=file]').setInputFiles({ ...png, name });
  await page.getByRole('button', { name: 'OK' }).click();
  const row = page.locator('.row').filter({ hasText: name });
  await expect(row).toContainText('Por rever', { timeout: 15000 });
  await page.getByText('Pendentes', { exact: true }).click();
  await expect(row.getByText(/Falha na extração/)).toBeVisible();
  await row.click();
  await page.getByRole('button', { name: 'Tentar novamente' }).click();
  await expect(row).toContainText('Por rever', { timeout: 15000 });
  await row.click();
  await page.getByText('Rever fatura').click();
  await expect(page.getByLabel('Valor total')).toHaveValue('');
  const save = page.getByRole('button', { name: 'Guardar' });
  await expect(save).toBeDisabled();
  await page.getByLabel('Nome do emitente').fill(issuer);
  await save.click();
  await expect(page.getByText('Por rever')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Tentar novamente' })).toBeVisible();
  await page.getByText('Rever fatura').click();
  await fillInvoice(page, issuer);
  await submitInvoice(page, issuer, 'Aceitar');
  await expect(page.getByText('Tentar novamente')).toHaveCount(0);
  await page.getByText('Editar fatura').click();
  await stubCategorySuggestions(page);
  await page.route('**/api/invoices/*/extract', route => route.fulfill({ json: { text: 'Recuperado' } }));
  await page.getByRole('button', { name: 'Extrair texto' }).click();
  await expect(page.getByLabel('Texto extraído')).toHaveValue('Recuperado');
  await page.getByText('Remover ficheiro').click();
  await page.getByLabel('Texto extraído').clear();
  await submitInvoice(page, issuer, 'Guardar');
  await expect(page.getByText('Sem ficheiro')).toBeVisible();
  await confirmDeletion(page, issuer);
});

async function stubCategorySuggestions(page: Page) {
  await page.route('**/api/invoices/category-suggestions', route =>
    route.fulfill({ json: { matches: {}, alternatives: {} } }));
}

async function invoiceScan(page: Page, format: string) {
  const mimeType = 'image/' + format;
  const bytes = await page.evaluate(type => {
    const canvas = document.createElement('canvas');
    canvas.width = 900;
    canvas.height = 300;
    const context = canvas.getContext('2d')!;
    context.fillStyle = 'white';
    context.fillRect(0, 0, 900, 300);
    context.fillStyle = 'black';
    context.font = '58px Arial';
    context.fillText('Fatura 12345', 40, 100);
    context.fillText('Invoice 67890', 40, 200);
    return canvas.toDataURL(type).split(',')[1]!;
  }, mimeType);
  return { name: 'scan.' + format, mimeType, buffer: Buffer.from(bytes, 'base64') };
}

test('AI warnings open details and only details offer retry', async ({ page }) => {
  const invoice = { id: 8, filename: 'AI.pdf', status: 'TO_REVIEW', processingError: 'AI', categories: [] };
  let queued = false;
  await page.route('**/api/invoices/8', route => route.fulfill({ json: invoice }));
  await page.route('**/api/invoices?*', route => {
    const items = queued ? [{ ...invoice, status: 'WAITING' }] : [invoice];
    return route.fulfill({ json: { items, more: false } });
  });
  await page.route('**/api/invoices/8/retry', route => {
    expect(route.request().method()).toBe('POST');
    queued = true;
    return route.fulfill({ status: 202 });
  });
  const warning = page.getByText('Falha no preenchimento por IA');
  const retry = page.getByRole('button', { name: 'Tentar novamente' });
  await page.goto('/');
  await expect(warning).toBeVisible();
  await expect(retry).toHaveCount(0);
  await page.getByText('Pendentes', { exact: true }).click();
  await expect(warning).toBeVisible();
  await expect(retry).toHaveCount(0);
  await warning.click();
  await expect(page.getByRole('heading', { name: 'Detalhes da fatura' })).toBeVisible();
  await retry.click();
  await expect(page.getByText('Em espera')).toBeVisible();
  await expect(page.getByText('Pendentes', { exact: true })).toHaveAttribute('aria-current', 'page');
  await expect(page.locator('.row[href]')).toHaveCount(0);
  await expect(page.getByText('Tentar novamente')).toHaveCount(0);
});

test('pending rows stay locked and refresh until ready for review', async ({ page }) => {
  const waiting = { id: 2, filename: 'b.pdf', status: 'WAITING', categories: [] };
  const processing = { id: 1, filename: 'a.pdf', status: 'PROCESSING', categories: [] };
  let finished = false;
  await page.route('**/api/invoices?*', route => {
    const review = { ...processing, status: 'TO_REVIEW', issuer: 'Loja' };
    const items = [waiting, finished ? review : processing];
    return route.fulfill({ json: { items, more: false } });
  });
  await page.goto('/');
  await page.getByText('Pendentes', { exact: true }).click();
  await expect(page.getByText('Em espera')).toBeVisible();
  await expect(page.getByText('Em processamento')).toBeVisible();
  await expect(page.locator('.row[href]')).toHaveCount(0);
  await page.getByText('Carregar fatura').click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await page.getByText('Cancelar').click();
  await page.getByText('Pendentes', { exact: true }).click();
  await expect(page.getByText('a.pdf')).toBeVisible();
  finished = true;
  await expect(page.locator('.row[href]')).toContainText('Por rever', { timeout: 8000 });
  await page.getByText('Todas', { exact: true }).click();
  await expect(page.locator('.row[href]')).toContainText('Por rever');
});

test('accepts a complete review in place and can retry a failed request', async ({ page }) => {
  const invoice = {
    id: 123, status: 'TO_REVIEW', issuer: 'Loja', issueDate: '2026-02-19',
    total: '12.30', description: 'Luz', categories: ['6241']
  };
  await page.route('**/api/invoices/123', route => route.fulfill({ json: invoice }));
  const endpoint = '**/api/invoices/123/accept';
  await page.route(endpoint, route => {
    expect(route.request().method()).toBe('POST');
    return route.fulfill({ json: { ...invoice, status: 'ACCEPTED' } });
  });
  await page.route(endpoint, route => route.fulfill({ status: 500 }), { times: 1 });
  await page.goto('/#/faturas/123');
  const accept = page.getByRole('button', { name: 'Aceitar' });
  await accept.click();
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page.getByText('Por rever')).toBeVisible();
  await accept.click();
  await expect(page.getByText('Aceite')).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);
  await expect(accept).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Editar fatura' })).toBeVisible();
  await expect(page).toHaveURL(/#\/faturas\/123$/);
});

test('review opens with editable suggestions and requires a category', async ({ page }) => {
  const text = 'Loja 501234567 FT 123';
  await page.route('**/api/invoices/123', route => route.fulfill({ json: {
    id: 123, status: 'TO_REVIEW', issuer: 'Loja', taxId: '501234567', number: 'FT 123',
    issueDate: '2026-02-19', total: '12.30', description: 'Luz', extractText: text,
    categories: [], file: { filename: 'fatura.pdf' }
  } }));
  await page.goto('/#/faturas/123');
  await expect(page.getByRole('button', { name: 'Aceitar' })).toBeDisabled();
  await expect(page.getByRole('alert')).toHaveCount(0);
  await page.getByRole('link', { name: 'Rever fatura' }).click();
  const issuer = page.getByLabel('Nome do emitente');
  await expect(page.getByLabel('Texto extraído')).toHaveValue(text);
  await expect(issuer).toHaveValue('Loja');
  await expect(page.getByLabel('Identificação fiscal')).toHaveValue('501234567');
  await expect(page.getByLabel('Número da fatura')).toHaveValue('FT 123');
  await expect(page.getByLabel('Data de emissão')).toHaveValue('2026-02-19');
  await expect(page.getByLabel('Valor total')).toHaveValue('12,30');
  await expect(page.getByLabel('Descrição')).toHaveValue('Luz');
  await expect(page.getByRole('button', { name: 'Guardar' })).toBeEnabled();
  await expect(page.getByRole('button', { name: 'Aceitar' })).toBeDisabled();
  await issuer.fill('Loja Lda');
  await page.getByRole('searchbox').fill('agua');
  await page.getByLabel('6243 · Água').check();
  await expect(page.getByRole('button', { name: 'Aceitar' })).toBeEnabled();
});

test('manual attachment extraction reads JPEG and PNG', async ({ page }) => {
  await page.goto('/#/registar');
  const text = page.getByLabel('Texto extraído');
  await expect(text).toBeVisible();
  for (const format of ['jpeg', 'png']) {
    await page.locator('[type=file]').setInputFiles(await invoiceScan(page, format));
    await expect(text).toHaveValue(/12345[\s\S]*67890/);
    await text.clear();
  }
});

test('recognizes images and retries the saved attachment without overwriting corrections', async ({ page }) => {
  await stubCategorySuggestions(page);
  const issuer = 'Teste OCR ' + Date.now();
  await page.goto('/#/registar');
  const retry = page.getByRole('button', { name: 'Extrair texto' });
  const text = page.getByLabel('Texto extraído');
  await fillInvoice(page, issuer);
  await expect(retry).toHaveCount(0);
  await page.locator('[type=file]').setInputFiles(await invoiceScan(page, 'webp'));
  await expect(text).toHaveValue(/12345[\s\S]*67890/);
  await text.fill('Corrigido');
  page.once('dialog', dialog => dialog.dismiss());
  await retry.click();
  await expect(retry).toBeEnabled();
  await expect(text).toHaveValue('Corrigido');
  await submitInvoice(page, issuer, 'Aceitar');
  await page.getByText('Editar fatura').click();
  page.once('dialog', dialog => dialog.accept());
  await retry.click();
  await expect(text).toHaveValue(/12345[\s\S]*67890/);
  await submitInvoice(page, issuer, 'Guardar');
  await confirmDeletion(page, issuer);
});

test('blocks submission while extracting and ignores superseded requests', async ({ page }) => {
  const first = Promise.withResolvers<void>();
  const second = Promise.withResolvers<void>();
  let count = 0;
  await page.route('**/api/invoices/extract', async route => {
    const stale = ++count === 1;
    await (stale ? first : second).promise;
    await route.fulfill({ json: { text: stale ? 'Anterior' : 'Atual' } });
  });
  await page.goto('/#/registar');
  await fillInvoice(page, 'Teste de troca');
  const picker = page.locator('[type=file]');
  const submit = page.getByRole('button', { name: 'Guardar' });
  await picker.setInputFiles(png);
  await expect(page.getByRole('status')).toContainText('A extrair');
  await expect(submit).toBeDisabled();
  await page.getByLabel('Descrição').press('Enter');
  await picker.setInputFiles({ ...png, name: 'outra.png' });
  await expect.poll(() => count).toBe(2);
  first.resolve();
  await expect(submit).toBeDisabled();
  second.resolve();
  await expect(page.getByLabel('Texto extraído')).toHaveValue('Atual');
  await expect(submit).toBeEnabled();
  await page.getByText('Remover ficheiro').click();
  await expect(page.getByRole('button', { name: 'Extrair texto' })).toHaveCount(0);
});
