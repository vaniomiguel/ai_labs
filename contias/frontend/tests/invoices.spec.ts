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

async function save(page: Page, issuer: string) {
  await page.getByRole('button', { name: 'Guardar fatura' }).click();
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

test('only highlights fields after leaving them and requires a category to save', async ({ page }) => {
  await page.goto('/#/registar');
  const submit = page.getByRole('button', { name: 'Guardar fatura' });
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

test('manual entry permits an attachment without text', async ({ page }) => {
  const issuer = 'Teste manual ' + Date.now();
  await page.goto('/');
  await page.getByText('Registar fatura').click();
  await fillInvoice(page, issuer);
  await page.getByLabel('Identificação fiscal').fill('IE00123A');
  await page.locator('[type=file]').setInputFiles(png);
  await save(page, issuer);
  await page.getByText('Voltar às faturas').click();
  await page.getByText(issuer).click();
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
  await page.locator('[type=file]').setInputFiles(png);
  await expect(dialog).toBeHidden();
  await expect(page.getByText(png.name)).toBeVisible();
  await fillInvoice(page, issuer);
  await page.getByText('Remover ficheiro').click();
  await page.getByLabel('Texto extraído').fill('   ');
  await expect(page.getByText('Guardar fatura')).toBeDisabled();
  await expect(page.getByText('Escolha um ficheiro.')).toBeVisible();
  await page.locator('[type=file]').setInputFiles(png);
  await expect(page.getByText(/Não foi possível extrair/)).toBeVisible();
  await save(page, issuer);
  await page.getByText('Editar fatura').click();
  await page.route('**/api/invoices/*/extract', route => route.fulfill({ json: { text: 'Recuperado' } }));
  await page.getByRole('button', { name: 'Extrair texto' }).click();
  await expect(page.getByLabel('Texto extraído')).toHaveValue('Recuperado');
  await page.getByText('Remover ficheiro').click();
  await page.getByLabel('Texto extraído').clear();
  await save(page, issuer);
  await expect(page.getByText('Sem ficheiro')).toBeVisible();
  await confirmDeletion(page, issuer);
});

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

test('upload reads JPEG and PNG and only requests suggestions on the first upload', async ({ page }) => {
  let requests = 0;
  await page.route('**/api/invoices/autofill', route => {
    requests++;
    return route.fulfill({ json: {} });
  });
  await page.goto('/#/carregar');
  await expect(page.getByText('Selecionar ficheiro')).toBeEnabled();
  const text = page.getByLabel('Texto extraído');
  for (const format of ['jpeg', 'png']) {
    await page.locator('[type=file]').setInputFiles(await invoiceScan(page, format));
    await expect(text).toHaveValue(/12345[\s\S]*67890/);
    await expect(page.getByLabel('Nome do emitente')).toHaveValue('');
    await text.clear();
  }
  expect(requests).toBe(1);
});

async function uploadWithText(page: Page, text: string) {
  await page.route('**/api/invoices/extract', route => route.fulfill({ json: { text } }));
  await page.goto('/#/carregar');
  await expect(page.getByText('Selecionar ficheiro')).toBeEnabled();
  await page.locator('[type=file]').setInputFiles(png);
}

test('blocks the form until suggestions arrive and allows corrections', async ({ page }) => {
  const pending = Promise.withResolvers<void>();
  const text = 'Loja 501234567 FT 123\nLuz 12,30 19/02/2026';
  await page.route('**/api/invoices/autofill', async route => {
    expect(route.request().postDataJSON()).toEqual({ text });
    await pending.promise;
    await route.fulfill({ json: {
      issuer: 'Loja', taxId: '501234567', number: 'FT 123',
      issueDate: '2026-02-19', total: '12.30', description: 'Luz'
    } });
  });
  await uploadWithText(page, text);
  const issuer = page.getByLabel('Nome do emitente');
  await expect(page.getByLabel('Texto extraído')).toHaveValue(text);
  await expect(issuer).toBeDisabled();
  await expect(page.getByText('Guardar fatura')).toBeDisabled();
  pending.resolve();
  await expect(issuer).toHaveValue('Loja');
  await expect(page.getByLabel('Identificação fiscal')).toHaveValue('501234567');
  await expect(page.getByLabel('Número da fatura')).toHaveValue('FT 123');
  await expect(page.getByLabel('Data de emissão')).toHaveValue('2026-02-19');
  await expect(page.getByLabel('Valor total')).toHaveValue('12,30');
  await expect(page.getByLabel('Descrição')).toHaveValue('Luz');
  await expect(page.locator('input:checked')).toHaveCount(0);
  await expect(page.getByText('Guardar fatura')).toBeDisabled();
  await expect(page.getByRole('alert')).toHaveCount(0);
  await issuer.fill('Loja Lda');
});

test('keeps OCR and the file available for manual entry on AI failure', async ({ page }) => {
  await page.route('**/api/invoices/autofill', route => route.fulfill({ status: 503 }));
  await uploadWithText(page, 'Invoice 123');
  await expect(page.getByRole('alert')).toContainText('Preencha os campos manualmente');
  await expect(page.getByLabel('Texto extraído')).toHaveValue('Invoice 123');
  await expect(page.getByText(png.name)).toBeVisible();
  await page.getByLabel('Nome do emitente').fill('Loja');
  await expect(page.getByText('Guardar fatura')).toBeDisabled();
});

test('skips autofill on blank OCR', async ({ page }) => {
  let called = false;
  await page.route('**/api/invoices/autofill', route => {
    called = true;
    return route.abort();
  });
  await uploadWithText(page, '   ');
  await expect(page.getByRole('alert')).toContainText('Não foi possível extrair');
  await expect(page.getByLabel('Nome do emitente')).toBeEnabled();
  expect(called).toBe(false);
});

test('recognizes images and retries the saved attachment without overwriting corrections', async ({ page }) => {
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
  await save(page, issuer);
  await page.getByText('Editar fatura').click();
  page.once('dialog', dialog => dialog.accept());
  await retry.click();
  await expect(text).toHaveValue(/12345[\s\S]*67890/);
  await save(page, issuer);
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
  const submit = page.getByRole('button', { name: 'Guardar fatura' });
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
