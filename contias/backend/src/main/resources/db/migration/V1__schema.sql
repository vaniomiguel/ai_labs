create table category (
    code text primary key,
    label text not null,
    parent text references category(code)
);

create table invoice (
    id bigint generated always as identity primary key,
    issue_date date,
    total numeric(19,2) check (total > 0),
    issuer text,
    tax_id text,
    number text,
    description text,
    extract_text text,
    status text not null check (status in ('WAITING', 'PROCESSING', 'TO_REVIEW', 'ACCEPTED')),
    processing_error text check (processing_error in ('OCR', 'AI', 'PROCESSING')),
    last_saved_at timestamptz,
    created_at timestamptz not null default now(),
    check (status <> 'ACCEPTED' or (last_saved_at is not null and issue_date is not null
        and total is not null and nullif(trim(issuer), '') is not null
        and nullif(trim(description), '') is not null))
);

create unique index single_processing_invoice on invoice (status) where status = 'PROCESSING';
create index invoice_queue on invoice (status, created_at, id) where status in ('WAITING', 'PROCESSING');

create table invoice_category (
    invoice_id bigint references invoice on delete cascade,
    code text references category,
    primary key (invoice_id, code)
);

create table invoice_category_suggestion (
    invoice_id bigint references invoice on delete cascade,
    code text references category,
    evidence text not null,
    primary key (invoice_id, code)
);

create table attachment (
    invoice_id bigint primary key references invoice on delete cascade,
    filename text not null,
    media_type text not null,
    size_bytes integer generated always as (octet_length(content)) stored,
    content bytea not null
);
