create table category (
    code text primary key,
    label text not null,
    parent text references category(code)
);

create table invoice (
    id bigint generated always as identity primary key,
    issue_date date not null,
    total numeric(19,2) not null check (total > 0),
    issuer text not null,
    tax_id text,
    number text,
    description text not null,
    extract_text text,
    created_at timestamptz not null default now()
);

create table invoice_category (
    invoice_id bigint references invoice on delete cascade,
    code text references category,
    primary key (invoice_id, code)
);

create table attachment (
    invoice_id bigint primary key references invoice on delete cascade,
    filename text not null,
    media_type text not null,
    size_bytes integer generated always as (octet_length(content)) stored,
    content bytea not null
);
