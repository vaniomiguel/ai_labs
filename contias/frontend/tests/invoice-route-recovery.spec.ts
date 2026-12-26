import { expect, test } from '@playwright/test';
import type { Details } from '../src/app/features/invoices/invoice';

const invoice: Details = {
  id: 102,
  issuer: 'Loja recuperada',
  status: 'SAVED',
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

for (const view of ['detail', 'editor'] as const) {
  test(`loads the next invoice after a missing invoice in the ${view}`, async ({ page }) => {
    const suffix = view === 'editor' ? '/editar' : '';
    await page.route('**/api/categories', route =>
      route.fulfill({ json: { categories: [], maxFileBytes: 1024 } })
    );
    await page.route('**/api/invoices/101', route => route.fulfill({ status: 404 }));
    await page.route('**/api/invoices/102', route => route.fulfill({ json: invoice }));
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
