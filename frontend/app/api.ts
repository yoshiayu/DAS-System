export type Person = { username: string; roles: string[] };
export type SchoolClass = { id: number; academic_year: number; semester: string; name: string; session_id: number | null; rubric_id: string | null; phase: string | null };
export type Student = { id: number; classId: number; studentNumber: string; name: string; githubLogin: string | null; active: boolean; yearLevel?:number|null; githubUserId?:number|null; commitEmail?:string|null; responsibility?:string|null; notes?:string|null };
export type Team = { id: number; class_id: number; name: string; project_name: string; format: number; baseline_ref: string | null; development_theme?:string|null; development_purpose?:string|null; start_date?:string|null; end_date?:string|null; difficulty?:string|null; final_ref?:string|null; finalized_at: string | null };
export type MemberOption = { id: number; name: string; student_number: string; roles: string };
export type Role = { code: string; name: string; responsibility: string };
export type Item = { code: string; category: string; name: string; description: string; points: number; position: number; sourcePage: number };
export type Evidence = { id: number; title: string; notes: string; source_url: string | null; deliverable_id?:number|null; file_name?:string|null };
export type Mark = { studentKey: number; itemCode: string; grade: string; evidenceId: number | null; comment: string; substituteActivity?: string | null; points: number };
export type Member = { id: number; name: string; number: string; roles: string[] };
export type Individual = { studentId: number; name: string; number: string; roles: string[]; teamPoints: number | null; rolePoints: number | null; individualPoints: number | null; total: number | null; rank: string | null };
export type Summary = { total: number; maximum: number; average: number; rank: string };
export type Assessment = { sessionId: number; teamId: number; teamName: string; className: string; rubricId: string; yeasVersion?:string|null; phase: string; revision: number; finalized: boolean; items: Item[]; members: Member[]; marks: Mark[]; result: { individuals: Individual[]; summary: Summary | null; gradedItems: number; requiredItems: number } };
export type Check = { code: string; category: string; name: string; description: string; due_date: string; due_label:string; status: string; note: string; overdue: boolean };
export type Deliverable = { id: number; title: string; category: string; source_url: string | null; submitted_at: string | null; file_name: string | null };
export type Repository = { id: number; owner: string; repo: string; ref: string };
export type Job = { id: number; kind: string; status: string; error: string | null; completed_at?: string | null; result?: SourceResult | ActivityResult };
export type TechnologyEvidence = {state:"DECLARED"|"REFERENCED"|"IMPLEMENTED";path:string};
export type SourceInventory = {path:string;language:string;codeLines:number;javaMethods:number;javaTypes:number;parseErrors:number;test:boolean;database:boolean;changed:boolean};
export type SourceResult = {architecture?:Record<string,string[]>;
  quality?:{path:string;line:number;rule:string;message:string;status:string}[];
  javaQuality?:{selectedFiles:number;skippedFiles:number;engines:Record<string,{errors:number;truncated:boolean;unavailable:boolean}>;
    findings:{engine:string;path:string;line:number;rule:string;message:string;status:string}[]};
  schema?:{path:string;ddl:Record<string,number>}[];
  testResults?:{path:string;type:string;tests?:number;passed?:number;failures?:number;errors?:number;skipped?:number;
    counters?:Record<string,{covered:number;missed:number}>}[]; technologyUse?:Record<string,TechnologyEvidence[]>;inventory?:SourceInventory[];testFiles?:SourceInventory[];databaseFiles?:SourceInventory[]; partial: boolean; baseline: string; skipped: number; excluded: number; languages: Record<string, { files: number; codeLines: number; added: number; deleted: number; javaMethods: number; testFiles: number; sqlMigrations: number }>; technologies: Record<string,string[]>; changes: { path: string; language: string; added: number; deleted: number; kind: string }[] };
export type ActivityResult = { partial: boolean; period?:{from?:string;to?:string}; projectsFieldStatus?:string;metricsAsOf?:string;syncMode?:"FULL"|"PERIOD"|"INCREMENTAL";
  workflows?:{status:"COMPLETE"|"PARTIAL"|"RATE_LIMITED"|"UNAVAILABLE";rows:{id:number;name:string;status:string;conclusion:string;sha:string;ref:string;event:string;createdAt:string;url:string}[]};
  issueMetrics?:Record<string,number|{numerator:number;denominator:number}>;
  studentChanges?:{studentId:number;commits:number;sampledCommits:number;added:number;deleted:number;files:number}[];
  issueComments?:{issue:number;author:string;createdAt:string;url:string;summary:string}[];
  branches?:{name:string;sha:string;protected:boolean}[]; issues: { number: number; title: string; state: string; url: string; issueBodyChecks: Record<string,boolean>; managementChecks?:Record<string,boolean>; projectFields?:{field:string;value:string;project:string;url:string}[]; milestone?:string;milestoneDueAt?:string;dueDate?:string;classification?:string }[]; commits: { sha: string; title: string; author: string; studentId: number | null; url: string; kind?:string;
    change?:{added:number;deleted:number;files:number;possiblyPartial:boolean}; coauthors?:string[] }[]; pullRequests: { number: number; title: string; author: string; url: string }[]; reviews: { pullRequest: number; author: string; state: string; url: string }[] };
export type Audit = { id: number; username: string; action: string; subject: string; created_at: string; deletable:boolean };

export const gradeLabels: Record<string,string> = { S: "S · 100%", A: "A · 80%", B: "B · 60%", C: "C · 40%", D: "D · 20%", NOT_DONE: "未実施 · 0%" };
export const categories: Record<string,string> = { TEAM: "チーム全体評価", PL: "PL", TL: "TL", DL: "DL", DBL: "DBL", QAL: "QAL", INDIVIDUAL: "個人開発評価" };
export const deliverableTypes: Record<string,string> = { REQUIREMENTS: "要件定義書", PROTOTYPE: "プロトタイプ", APPLICATION: "アプリケーション", SLIDES: "発表用スライド", REPOSITORY: "GitHubリポジトリ" };
export const checkStatus: Record<string,string> = { UNREVIEWED: "未確認", NOT_SUBMITTED: "未提出", SUBMITTED: "提出済み", INSUFFICIENT: "内容不足", VERIFIED: "確認済み", ACCESS_DENIED: "閲覧権限不足" };

export class ApiError extends Error {
  constructor(public status: number, message: string, public details?:Record<string,unknown>) { super(message); }
}

export async function api<T>(path: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers);
  if (init?.method && init.method !== "GET") {
    const csrfResponse = await fetch("/api/v1/auth/csrf", { cache: "no-store" });
    if (!csrfResponse.ok) throw new ApiError(csrfResponse.status, "セッションを開始できません。");
    const csrf = await csrfResponse.json() as { header: string; token: string };
    headers.set(csrf.header, csrf.token);
  }
  if (typeof init?.body === "string") headers.set("Content-Type", "application/json");
  const result = await fetch("/api/v1" + path, { ...init, headers, cache: "no-store" });
  if (!result.ok) {
    const problem = await result.json().catch(() => ({})) as { detail?: string } & Record<string,unknown>;
    throw new ApiError(result.status, problem.detail ?? (result.status === 401
      ? "ログイン情報を確認してください。" : result.status === 403 ? "操作に必要な権限がありません。" : result.status === 429 ? "試行回数の上限に達しました。時間を置いて再度お試しください。" : "操作を完了できませんでした。"),problem);
  }
  if (result.status === 204 || !result.headers.get("content-type")?.includes("json")) return undefined as T;
  return result.json() as Promise<T>;
}

export function write<T>(path: string, body: unknown, method = "POST") {
  return api<T>(path, { method, body: JSON.stringify(body) });
}

export function query(path: string, values: Record<string,string | number | undefined | null>) {
  const params = new URLSearchParams();
  Object.entries(values).forEach(([key,value]) => { if (value != null) params.set(key,String(value)); });
  return path + "?" + params.toString();
}

export const num = (value: number | null | undefined) => value == null ? "—" : new Intl.NumberFormat("ja-JP", { maximumFractionDigits: 2 }).format(value);
export const date = (value: string | null) => value ? new Intl.DateTimeFormat("ja-JP", { timeZone: "Asia/Tokyo", dateStyle: "medium", timeStyle: "short" }).format(new Date(value)) : "—";
