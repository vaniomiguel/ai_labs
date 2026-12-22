import { Component, DestroyRef, ElementRef, inject, signal, ViewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, EMPTY, finalize, forkJoin, map, of, type Subscription, switchMap, tap, timer } from 'rxjs';
import { Api, problem, type Category, type Catalog, type Details, type Mode } from './api';
import { copy } from './pt-PT';

const categoryDelayMs = 250;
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
    extractText: ''
  });
  readonly fields = this.form.controls;
  readonly ready = signal(false);
  readonly busy = signal(false);
  readonly extracting = signal(false);
  readonly extractionWarning = signal(false);
  readonly autofilling = signal(false);
  readonly autofillWarning = signal(false);
  private extraction?: Subscription;
  readonly error = signal('');
  readonly categoryQuery = new FormControl('', { nonNullable: true });
  readonly categoryStatus = signal<'all' | 'loading' | 'matches' | 'error'>('all');
  private catalog: Category[] = [];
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
    this.watchCategorySearch();
    this.route.paramMap.pipe(
      tap(params => {
        this.cancelExtraction();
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

  private watchCategorySearch() {
    this.categoryQuery.valueChanges.pipe(
      map(value => value.trim()),
      switchMap(query => {
        if (!query) return of(this.catalog);
        this.categoryStatus.set('loading');
        return timer(categoryDelayMs).pipe(
          switchMap(() => this.api.catalog(query)),
          map(result => result.categories),
          catchError(() => of(null))
        );
      }),
      takeUntilDestroyed(this.destroy)
    ).subscribe(items => {
      if (!items) {
        this.categoryStatus.set('error');
        return;
      }
      this.showCategories(items);
      this.categoryStatus.set(this.categoryQuery.value.trim() ? 'matches' : 'all');
    });
  }

  private showCategories(items: Category[]) {
    this.children.clear();
    for (const item of items) {
      if (!item.parent) continue;
      const group = item.code.slice(0, 2);
      this.children.set(group, [...(this.children.get(group) ?? []), item]);
    }
    this.groups = this.catalog.filter(item => !item.parent && this.children.has(item.code));
  }

  private initialize(catalog: Catalog, invoice: Details | null) {
    this.limit = catalog.maxFileBytes;
    this.catalog = catalog.categories;
    this.labels = new Map(this.catalog.map(item => [item.code, item.label]));
    this.categoryQuery.reset();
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
  }

  leaveCategories(event: FocusEvent) {
    const section = event.currentTarget;
    if (section instanceof HTMLElement && event.relatedTarget instanceof Node && section.contains(event.relatedTarget)) {
      return;
    }
    this.fields.categories.markAsTouched();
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
    this.cancelExtraction();
    this.fileError = this.validateFile(file);
    this.file = this.fileError ? null : file;
    if (this.file) {
      const initialUpload = this.selectingInvoice;
      this.selectingInvoice = false;
      this.extract(initialUpload);
    }
    input.value = '';
  }

  private validateFile(file: File) {
    if (file.size > this.limit) return this.t.size;
    if (!file.size || !/\.(pdf|png|jpe?g|webp)$/i.test(file.name)) return this.t.badFile;
    return '';
  }

  clearFile() {
    this.cancelExtraction();
    if (this.fileError) {
      this.fileError = '';
      return;
    }
    this.remove = !this.file && !!this.original && !this.remove;
    this.file = null;
  }

  get attachmentError() {
    return this.fileError || (this.upload && !this.file ? this.t.errors.file : '');
  }

  get canSave() {
    return this.form.valid && !this.attachmentError && !this.busy() && !this.extracting();
  }

  save() {
    if (!this.canSave) return;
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

  get canExtract() {
    return !!this.file || (!!this.original && !this.remove);
  }

  extract(initialUpload = false) {
    if (!this.canExtract || this.extracting() || this.busy()) return;
    this.extractionWarning.set(false);
    this.autofillWarning.set(false);
    this.autofilling.set(initialUpload);
    this.extracting.set(true);
    this.extraction = this.api.extract(this.file, this.id).pipe(
      switchMap(({ text }) => {
        if (!this.applyText(text) || !initialUpload) return EMPTY;
        return this.api.autofill(text).pipe(catchError(() => {
          this.autofillWarning.set(true);
          return EMPTY;
        }));
      }),
      takeUntilDestroyed(this.destroy),
      finalize(() => {
        this.autofilling.set(false);
        this.extracting.set(false);
      })
    ).subscribe({
      next: fields => {
        if (fields.total) fields.total = fields.total.replace('.', ',');
        this.form.patchValue(fields);
      },
      error: () => this.extractionWarning.set(true)
    });
  }

  private applyText(text: string) {
    if (!text?.trim()) {
      this.extractionWarning.set(true);
      return false;
    }
    const control = this.fields.extractText;
    if (control.value.trim() && !window.confirm(this.t.replaceText)) return false;
    control.setValue(text);
    control.markAsDirty();
    return true;
  }

  private cancelExtraction() {
    this.extraction?.unsubscribe();
    this.extractionWarning.set(false);
    this.autofillWarning.set(false);
  }
}
