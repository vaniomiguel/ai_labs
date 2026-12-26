import type { Routes } from '@angular/router';
import { InvoiceEditor } from './features/invoices/editor/invoice-editor';
import { InvoiceUpload } from './features/invoices/upload/invoice-upload';
import { InvoiceList } from './features/invoices/list/invoice-list';
import { InvoiceDetail } from './features/invoices/detail/invoice-detail';

export const routes: Routes = [
  { path: '', component: InvoiceList },
  { path: 'registar', component: InvoiceEditor, data: { mode: 'manual' } },
  { path: 'carregar', component: InvoiceUpload },
  { path: 'faturas/:id/editar', component: InvoiceEditor, data: { mode: 'edit' } },
  { path: 'faturas/:id', component: InvoiceDetail },
  { path: '**', redirectTo: '' }
];
