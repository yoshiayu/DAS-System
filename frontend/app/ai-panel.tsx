"use client";
import { Sparkles } from "lucide-react";
import { date, gradeLabels, query, write, type Evidence, type Item } from "./api";
import type { Runner } from "./directory";
import { Badge, ErrorNote, Field, Form, Panel, useData } from "./ui";

type AiRun = { id:number; student_key:number; item_code:string; status:string; error:string|null };
type AiResult = { id:number; student_key:number|null; item_code:string; model:string; created_at:string;
  suggestion:{grade:string|null;reason:string;evidenceIds:number[];recommendedPoints?:number;
    confirmedFacts?:string[];missingInformation?:string[];uncertainties?:string[];strengths?:string[];improvementSuggestions?:string[]}; decision:"REFERENCED"|"DISMISSED"|null; review_reason:string|null };

export function AiPanel({ sessionId,teamId,studentKey,items,evidence,editable,run,pending }: {
  sessionId:number;teamId:number;studentKey:number;items:Item[];evidence:Evidence[];editable:boolean;run:Runner;pending:boolean;
}) {
  const provider=useData<{provider:string;model:string}>("/ai/status");
  const enabled=provider.data?.provider!==undefined && provider.data.provider!=="disabled";
  const options={sessionId,teamId};
  const results=useData<AiResult[]>(query("/ai/results",options),enabled?4000:undefined);
  const jobs=useData<AiRun[]>(enabled?query("/ai/jobs",options):null,4000);
  const itemNames=new Map(items.map(item=>[item.code,item.name]));
  const matching=results.data?.filter(result=>(result.student_key??0)===studentKey && itemNames.has(result.item_code))??[];
  const recentJobs=jobs.data?.filter(job=>job.student_key===studentKey && itemNames.has(job.item_code) && job.status!=="SUCCEEDED").slice(0,5)??[];
  if (!enabled && !matching.length && !results.error && !provider.error) return null;
  return <Panel title="AI評価支援" detail="候補と講師の判断を別々に記録します。採点は評価入力欄で行います。">
    <ErrorNote error={provider.error ?? jobs.error ?? results.error}/>
    {enabled && editable && <Form key={studentKey+":"+items[0]?.code} submit={values=>run(async()=>{
      await write("/ai/analyze",{sessionId,teamId,studentKey,itemCode:values.get("item"),
        evidenceIds:values.getAll("evidence").map(Number),externalApproved:values.get("approved")==="on"});
    },"AI分析を予約しました。")}>
      <Field label="AIに確認する評価項目"><select name="item" required>{items.map(item=><option key={item.code} value={item.code}>{item.name}</option>)}</select></Field>
      <Field label="AIに渡す評価根拠"><select name="evidence" required multiple>{evidence.map(row=><option key={row.id} value={row.id}>{row.title}</option>)}</select></Field>
      {provider.data?.provider==="openai" && <label className="actions"><input name="approved" type="checkbox" required/>外部送信と有料APIの利用を承認する</label>}
      <button className="button secondary" disabled={pending || !evidence.length}><Sparkles size={16}/>候補を生成</button>
    </Form>}
    {recentJobs.map(job=><div key={job.id} className="list-item"><div><strong>{itemNames.get(job.item_code)}</strong>{job.error && <p>{job.error}</p>}</div>
      <Badge tone={job.status==="FAILED"?"amber":"neutral"}>{job.status==="FAILED"?"失敗":job.status==="RUNNING"?"生成中":"待機中"}</Badge></div>)}
    {matching.slice(0,10).map(result=><div key={result.id} className="list-item">
      <div><strong>{itemNames.get(result.item_code)}</strong><p>{result.suggestion.reason}</p>
        <p className="note">根拠ID {result.suggestion.evidenceIds.join("、")} · {result.model} · {date(result.created_at)}</p>
        {Object.entries({confirmedFacts:"根拠で確認できた内容",missingInformation:"不足情報",uncertainties:"不確実性",
          strengths:"強み候補",improvementSuggestions:"改善提案"}).map(([key,label])=>{
            const points=result.suggestion[key as "confirmedFacts"|"missingInformation"|"uncertainties"|"strengths"|"improvementSuggestions"];
            return points?.length?<details key={key}><summary>{label}</summary><ul>{points.map((point,index)=><li key={index}>{point}</li>)}</ul></details>:null;
          })}
        {result.decision && <p className="note">{result.decision==="REFERENCED"?"参考にした":"見送った"} · {result.review_reason}</p>}
        {editable && <details><summary>講師判断を記録</summary><Form submit={values=>run(()=>write(`/ai/results/${result.id}/review`,{
          decision:values.get("decision"),reason:values.get("reason"),
        }),"講師判断を記録しました。")}>
          <Field label="候補への判断"><select name="decision"><option value="REFERENCED">参考にした</option><option value="DISMISSED">見送った</option></select></Field>
          <Field label="判断理由"><input name="reason" required maxLength={2000}/></Field>
          <button className="button secondary" disabled={pending}>判断を保存</button>
        </Form></details>}
      </div>
      <Badge>{result.suggestion.grade ? gradeLabels[result.suggestion.grade] +
        (result.suggestion.recommendedPoints!==undefined?` · ${result.suggestion.recommendedPoints}点`:"") : "根拠不足"}</Badge>
    </div>)}
  </Panel>;
}
