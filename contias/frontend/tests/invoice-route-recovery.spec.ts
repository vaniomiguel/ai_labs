import { expect, test } from '@playwright/test';
import type { Details } from '../src/app/features/invoices/invoice';

const invoice: Details = {
  id: 102,
  issuer: 'Loja recuperada',
  status: 'ACCEPTED',
  processingError: null,
  lastSavedAt: null,
  number: null,
  issueDate: null,
  total: null,
  categories: [],
  taxId: null,
  description: null,
  extractText: null,
  file: null
};

test.beforeEach(async ({ page }) => {
  await page.route('**/api/categories', route =>
    route.fulfill({ json: { categories: [], maxFileBytes: 1024 } })
  );
  await page.route('**/api/invoices/102', route => route.fulfill({ json: invoice }));
});

test('extracted text starts collapsed on each invoice and shows a dash when absent', async ({ page }) => {
  const extractText = 'Loja recuperada\nTotal 12,30 €';
  for (const id of [103, 104]) {
    await page.route(`**/api/invoices/${id}`, route =>
      route.fulfill({ json: { ...invoice, id, issuer: `Loja ${id}`, extractText } })
    );
  }
  await page.goto('/#/faturas/103');
  const toggle = page.locator('summary').filter({ hasText: 'Texto extraído' });
  const text = page.getByText(extractText, { exact: true });
  await expect(toggle).toBeVisible();
  await expect(text).toBeHidden();
  await toggle.click();
  await expect(text).toBeVisible();
  await toggle.press('Enter');
  await expect(text).toBeHidden();
  await toggle.press('Space');
  await expect(text).toBeVisible();

  await page.evaluate(() => { window.location.hash = '/faturas/104'; });
  await expect(page.getByRole('heading', { name: 'Loja 104' })).toBeVisible();
  await expect(toggle).toBeVisible();
  await expect(text).toBeHidden();

  await page.evaluate(() => { window.location.hash = '/faturas/102'; });
  await expect(page.locator('dt', { hasText: 'Texto extraído' }).locator('+ dd')).toHaveText('—');
  await expect(toggle).toHaveCount(0);
});

for (const view of ['detail', 'editor'] as const) {
  test(`loads the next invoice after a missing invoice in the ${view}`, async ({ page }) => {
    const suffix = view === 'editor' ? '/editar' : '';
    await page.route('**/api/invoices/101', route => route.fulfill({ status: 404 }));
    await page.goto(`/#/faturas/101${suffix}`);
    const missingMessage = page.getByText('Não foi possível encontrar a fatura.');
    await expect(missingMessage).toBeVisible();

    await page.evaluate(hash => { window.location.hash = hash; }, `/faturas/102${suffix}`);

    if (view === 'editor') {
      await expect(page.getByLabel('Nome do emitente')).toHaveValue(invoice.issuer ?? '');
    } else {
      await expect(page.getByRole('heading', { name: invoice.issuer ?? '' })).toBeVisible();
    }
    await expect(missingMessage).toBeHidden();
  });
}
