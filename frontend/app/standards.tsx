import { External } from "./ui";
import { gradeLabels } from "./api";

export type YeasCriterion={
  code:string; definition:string; purpose:string; checkPoints:string; passCondition:string;
  improvementCondition:string; failCondition:string; grades:Record<string,string>; sources:{title:string;url:string}[];
};
export type YeasCatalog={version:string|null;published:boolean;companyCount:number;criteria:Record<string,YeasCriterion>};

export function YeasCriterionDetails({criterion,assessment=false}: {criterion:YeasCriterion;assessment?:boolean}) {
  return <details className="yeas-criterion">
    <summary>{assessment?"評価基準と段階別の判定条件":"提出物の確認基準"}</summary>
    <dl>
      <dt>定義</dt><dd>{criterion.definition}</dd>
      <dt>評価目的</dt><dd>{criterion.purpose}</dd>
      <dt>確認ポイント</dt><dd>{criterion.checkPoints}</dd>
      {assessment ? Object.entries(gradeLabels).map(([grade,label])=>
        <div key={grade}><dt>{label}</dt><dd>{criterion.grades[grade]}</dd></div>) : <>
        <dt>合格基準</dt><dd>{criterion.passCondition}</dd>
        <dt>改善基準</dt><dd>{criterion.improvementCondition}</dd>
        <dt>不合格基準</dt><dd>{criterion.failCondition}</dd>
      </>}
    </dl>
    <ul>{criterion.sources.map(source=><li key={source.url}><External url={source.url}>{source.title}</External></li>)}</ul>
  </details>;
}
