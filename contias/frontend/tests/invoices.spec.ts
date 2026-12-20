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

test('upload requires text and a file only at creation', async ({ page }) => {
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
  await page.getByText('Guardar fatura').click();
  await expect(page.getByText('Introduza o texto disponível.')).toBeVisible();
  await expect(page.getByText('Escolha um ficheiro.')).toBeVisible();
  await page.locator('[type=file]').setInputFiles(png);
  await page.getByLabel('Texto extraído').fill('Parcial');
  await save(page, issuer);
  await page.getByText('Editar fatura').click();
  await page.getByText('Remover ficheiro').click();
  await page.getByLabel('Texto extraído').clear();
  await save(page, issuer);
  await expect(page.getByText('Sem ficheiro')).toBeVisible();
  await expect(page.getByText('Parcial')).toHaveCount(0);
  await confirmDeletion(page, issuer);
});
