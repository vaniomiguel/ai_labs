import { expect, test } from '@playwright/test';

test('category search preserves selections across groups and clearing', async ({ page }) => {
  await page.goto('/#/registar');
  const search = page.getByRole('searchbox', { name: 'Pesquisar categorias por nome ou código' });
  const water = page.getByLabel('6243 · Água');
  const groups = page.locator('.tree summary');
  await expect(groups.first()).toBeVisible();
  const initialGroups = await groups.allTextContents();
  await search.fill('AGUA');
  await search.press('Enter');
  await water.check();
  await expect(page.getByRole('checkbox')).toHaveCount(1);

  await search.fill('terrenos');
  await expect(page.getByRole('checkbox', { name: /Terrenos/ })).toHaveCount(2);
  await expect(groups).toHaveCount(2);
  await expect(page.getByRole('button', { name: /6243 · Água/ })).toBeVisible();

  await search.fill('xyz');
  await expect(page.getByText('Não foram encontradas categorias.')).toBeVisible();
  await search.fill('243');
  await expect(water).toBeChecked();
  await search.clear();
  await expect(groups).toHaveText(initialGroups);
  await page.getByText('62 · Fornecimentos e serviços externos', { exact: true }).click();
  await expect(water).toBeChecked();
  await expect(page.getByLabel('624 · Energia e fluidos')).toBeDisabled();
});

test('a new search cancels a pending request and recovers from errors', async ({ page }) => {
  await page.goto('/#/registar');
  const search = page.getByRole('searchbox');
  await page.route('**/api/categories?q=erro', route => route.fulfill({ status: 500 }));
  await search.fill('erro');
  await expect(page.getByRole('alert')).toContainText('Não foi possível concluir o pedido');

  const pending = '**/api/categories?q=625';
  await page.route(pending, () => {});
  const requested = page.waitForRequest(pending);
  const cancelled = page.waitForEvent('requestfailed', req => req.url().endsWith('?q=625'));
  await search.fill('625');
  await requested;
  await search.fill('agua');
  await cancelled;
  await expect(page.getByLabel('6243 · Água')).toBeVisible();
});
