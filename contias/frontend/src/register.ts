import { Component, DestroyRef, ElementRef, inject, signal, ViewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { forkJoin, of, switchMap, tap } from 'rxjs';
import { Api, problem, type Category, type Catalog, type Details, type Mode } from './api';
import { copy } from './pt-PT';

const nonBlank = [Validators.required, Validators.pattern(/\S/u)];
const totalPattern = /^(?!0+(?:[.,]0+)?$)\d{1,17}(?:[.,]\d{1,2})?$/;

@Component({
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './register.html'
})
export class Register {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly api = inject(Api);
  private readonly destroy = inject(DestroyRef);
  readonly t = copy;
  readonly mode: Mode = this.route.snapshot.data['mode'];
  readonly upload = this.mode === 'upload';
  selectingInvoice = this.upload;
  readonly form = inject(NonNullableFormBuilder).group({
    issuer: ['', nonBlank],
    taxId: ['', Validators.pattern(/^[\p{L}\p{N}]*$/u)],
    number: '',
    issueDate: ['', Validators.required],
    total: ['', [Validators.required, Validators.pattern(totalPattern)]],
    description: ['', nonBlank],
    categories: [[] as string[], Validators.required],
    extractText: ['', this.upload ? nonBlank : []]
  });
  readonly fields = this.form.controls;
  readonly ready = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  groups: Category[] = [];
  children = new Map<string, Category[]>();
  labels = new Map<string, string>();
  id = 0;
  limit = 0;
  original = '';
  file: File | null = null;
  remove = false;
  fileError = '';

  constructor() {
    this.route.paramMap.pipe(
      tap(params => {
        this.id = Number(params.get('id'));
        this.ready.set(false);
      }),
      switchMap(() => forkJoin({
        catalog: this.api.catalog(),
        invoice: this.mode === 'edit' ? this.api.load(this.id) : of(null)
      })),
      takeUntilDestroyed()
    ).subscribe({
      next: ({ catalog, invoice }) => this.initialize(catalog, invoice),
      error: error => this.error.set(problem(error))
    });
  }

  private loadCategories(catalog: Catalog) {
    this.limit = catalog.maxFileBytes;
    this.groups = catalog.categories.filter(item => !item.parent);
    this.children.clear();
    for (const item of catalog.categories) {
      this.labels.set(item.code, item.label);
      if (!item.parent) continue;
      const group = item.code.slice(0, 2);
      this.children.set(group, [...(this.children.get(group) ?? []), item]);
    }
  }

  private initialize(catalog: Catalog, invoice: Details | null) {
    this.loadCategories(catalog);
    this.file = null;
    this.remove = false;
    this.fileError = '';
    this.original = invoice?.file?.filename ?? '';
    if (invoice) {
      this.form.reset({
        ...invoice, number: invoice.number ?? '', taxId: invoice.taxId ?? '',
        extractText: invoice.extractText ?? '', total: invoice.total.replace('.', ',')
      });
    }
    this.ready.set(true);
  }

  ancestor(code: string) {
    return this.fields.categories.value.some(value => value !== code && value.startsWith(code));
  }

  toggle(code: string) {
    const control = this.fields.categories;
    const remaining = control.value.filter(value => !code.startsWith(value));
    if (!control.value.includes(code)) remaining.push(code);
    control.setValue(remaining.sort());
    control.markAsTouched();
  }

  @ViewChild('uploadDialog')
  set uploadDialog(dialog: ElementRef<HTMLDialogElement> | undefined) {
    dialog?.nativeElement.showModal();
  }

  cancelUpload() {
    void this.router.navigate(['/'], { replaceUrl: true });
  }

  choose(input: HTMLInputElement) {
    const file = input.files?.item(0);
    if (!file) return;
    this.fileError = this.validateFile(file);
    this.file = this.fileError ? null : file;
    if (this.file) this.selectingInvoice = false;
    input.value = '';
  }

  private validateFile(file: File) {
    if (file.size > this.limit) return this.t.size;
    if (!file.size || !/\.(pdf|png|jpe?g|webp)$/i.test(file.name)) return this.t.badFile;
    return '';
  }

  clearFile() {
    if (this.fileError) {
      this.fileError = '';
      return;
    }
    this.remove = !this.file && !!this.original && !this.remove;
    this.file = null;
  }

  save() {
    this.form.markAllAsTouched();
    if (this.upload && !this.file) this.fileError ||= this.t.errors.file;
    if (this.form.invalid || this.fileError) {
      this.error.set(this.t.invalid);
      document.querySelector<HTMLElement>('.ng-invalid:not(form), .invalid-file')?.focus();
      return;
    }
    if (this.busy()) return;
    this.busy.set(true);
    this.error.set('');
    const values = this.form.getRawValue();
    const entry = { ...values, total: values.total.replace(',', '.') };
    this.api.save(entry, this.file, this.mode, this.id, this.remove)
      .pipe(takeUntilDestroyed(this.destroy)).subscribe({
        next: result => void this.router.navigate(['/faturas', result?.id ?? this.id]),
        error: error => {
          this.error.set(problem(error));
          this.busy.set(false);
        }
      });
  }
}
