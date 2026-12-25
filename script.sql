create table analysis_result
(
    id                 bigint auto_increment
        primary key,
    resume_id          bigint        null,
    skills             text          null,
    education          text          null,
    experience         text          null,
    score              int           null,
    create_time        datetime      null,
    summary            varchar(2000) null,
    highlights         varchar(2000) null,
    skill_score        int           null,
    experience_score   int           null,
    structure_score    int           null,
    expression_score   int           null,
    completeness_score int           null,
    suggestions        varchar(5000) null,
    job_id             bigint        null comment '关联岗位ID'
);

create index idx_analysis_result_job_id
    on analysis_result (job_id);

create table job
(
    id           bigint auto_increment
        primary key,
    job_name     varchar(255) null,
    job_category varchar(255) null,
    company      varchar(255) null,
    city         varchar(255) null,
    salary_min   int          null,
    salary_max   int          null,
    education    varchar(255) null,
    experience   varchar(255) null,
    skills       text         null,
    description  text         null,
    requirement  text         null,
    create_time  datetime     null,
    owner_id     bigint       null comment '岗位发布者用户ID'
);

create index idx_job_owner_id
    on job (owner_id);

create table knowledge_chunk
(
    id               bigint auto_increment
        primary key,
    content          text   null,
    knowledge_doc_id bigint null,
    sort_order       int    null,
    user_id          bigint null
);

create index idx_chunk_user_doc
    on knowledge_chunk (user_id, knowledge_doc_id);

create table knowledge_doc
(
    id            bigint auto_increment
        primary key,
    chunk_count   int          null,
    file_name     varchar(255) null,
    file_path     varchar(255) null,
    format        varchar(255) null,
    status        varchar(255) null,
    upload_time   datetime(6)  null,
    user_id       bigint       null,
    error_message text         null
);

create table match_result
(
    id                 bigint auto_increment
        primary key,
    resume_id          bigint       null,
    job_id             bigint       null,
    skill_score        int          null,
    education_score    int          null,
    experience_score   int          null,
    total_score        int          null,
    create_time        datetime     null,
    report             text         null,
    city_match_score   int          null,
    expected_salary    int          null,
    final_score        int          null,
    preferred_city     varchar(255) null,
    salary_match_score int          null
);

create table message
(
    id          bigint auto_increment
        primary key,
    content     text         null,
    create_time datetime(6)  null,
    receiver_id bigint       not null,
    sender_id   bigint       not null,
    status      varchar(255) null,
    title       varchar(255) null,
    type        varchar(255) null,
    job_id      bigint       null comment '关联岗位ID'
);

create index idx_message_job_id
    on message (job_id);

create table resume
(
    id           bigint auto_increment
        primary key,
    user_id      bigint                             null,
    file_name    varchar(255)                       null,
    file_path    varchar(255)                       null,
    upload_time  datetime default CURRENT_TIMESTAMP null,
    content      longtext                           null,
    skills       varchar(255)                       null,
    education    varchar(255)                       null,
    experience   varchar(255)                       null,
    file_url     varchar(255)                       null,
    content_type varchar(255)                       null,
    error_msg    varchar(1000)                      null,
    file_hash    varchar(255)                       null,
    status       varchar(255)                       null
);

create table user
(
    id          bigint auto_increment
        primary key,
    username    varchar(255) null,
    password    varchar(255) null,
    email       varchar(255) null,
    create_time datetime     null,
    role        varchar(255) null,
    phone       varchar(255) null,
    avatar      varchar(255) null
);

create table company_info
(
    id           bigint auto_increment comment '主键'
        primary key,
    owner_id     bigint                             not null comment '企业管理员用户ID',
    company_name varchar(255)                       not null comment '企业名称（必须有）',
    company_logo varchar(500)                       null comment '企业logo',
    company_code varchar(100)                       null comment '企业统一标识（类似社会信用代码）',
    industry     varchar(100)                       null comment '所属行业',
    company_size varchar(50)                        null comment '公司规模（如：50-100人）',
    city         varchar(100)                       null comment '所在城市',
    address      varchar(255)                       null comment '详细地址',
    website      varchar(255)                       null comment '官网',
    company_desc text                               null comment '企业介绍',
    hr_name      varchar(100)                       null comment '联系人',
    hr_phone     varchar(50)                        null comment '联系电话',
    hr_email     varchar(100)                       null comment '联系邮箱',
    create_time  datetime default CURRENT_TIMESTAMP null comment '创建时间',
    update_time  datetime default CURRENT_TIMESTAMP null on update CURRENT_TIMESTAMP comment '更新时间',
    constraint uk_company_info_owner_id
        unique (owner_id),
    constraint fk_company_info_owner
        foreign key (owner_id) references user (id)
            on update cascade on delete cascade
)
    comment '企业信息表';

create index idx_company_info_company_code
    on company_info (company_code);

create index idx_company_info_company_name
    on company_info (company_name);


