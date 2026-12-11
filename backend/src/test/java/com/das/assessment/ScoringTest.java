package com.das.assessment;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ScoringTest {
    @ParameterizedTest
    @CsvSource({"S,8.0","A,6.4","B,4.8","C,3.2","D,1.6","NOT_DONE,0.0"})
    void exactRates(String grade,String points) {
        assertEquals(new BigDecimal(points),Scoring.Grade.valueOf(grade).points(8));
    }

    @ParameterizedTest
    @CsvSource({"100,S","90,S","89.999,A","80,A","79.999,B","70,B","69.999,C","60,C","59.999,D","0,D"})
    void gradeBoundaries(String score,String rank) {
        assertEquals(rank,Scoring.rank(new BigDecimal(score),1));
    }

    @Test
    void gradeUsesUnroundedAverage() {
        var result=Scoring.summarize(scores("89.999","90","90","89.995"));
        assertEquals(new BigDecimal("90.00"),result.average());
        assertEquals("A",result.rank());
    }

    @Test
    void pdfPage15Example() {
        int[][] subtotals={{34,35,17},{34,37,19},{34,28,14},{34,32,16},{34,30,15}};
        var totals=Arrays.stream(subtotals).map(row->BigDecimal.valueOf(Arrays.stream(row).sum())).toList();
        assertEquals(scores("86","90","76","82","79"),totals);
        assertEquals(List.of("A","S","B","A","B"),totals.stream().map(i->Scoring.rank(i,1)).toList());
        var result=Scoring.summarize(totals);
        assertEquals(new BigDecimal("413"),result.total());
        assertEquals(500,result.maximum());
        assertEquals(new BigDecimal("82.60"),result.average());
        assertEquals("A",result.rank());
    }

    @Test
    void singleAndConcurrentRoles() {
        assertEquals(new BigDecimal("34"),Scoring.roleAverage(scores("36","32")));
        assertEquals(new BigDecimal("32.04"),Scoring.roleAverage(scores("36","32","30","31","31.2")));
        assertEquals(new BigDecimal("40"),Scoring.roleAverage(scores("40")));
        assertEquals(new BigDecimal("37.333333333333"),Scoring.roleAverage(scores("40","32","40")));
        assertEquals(new BigDecimal("33"),Scoring.roleAverage(scores("40","32","28","32")));
    }

    @Test
    void teamMaxima() {
        for (int size : List.of(1,2,3,4,5)) {
            var result=Scoring.summarize(java.util.Collections.nCopies(size,new BigDecimal("100")));
            assertEquals(size*100,result.maximum());
            assertEquals(new BigDecimal("100.00"),result.average());
            assertEquals("S",result.rank());
        }
    }

    @Test
    void invalidValues() {
        assertThrows(IllegalArgumentException.class,()->Scoring.summarize(scores("101")));
        assertThrows(IllegalArgumentException.class,()->Scoring.summarize(scores("-1")));
        assertThrows(IllegalArgumentException.class,()->Scoring.summarize(List.of()));
        assertThrows(IllegalArgumentException.class,()->Scoring.roleAverage(scores("41")));
        assertThrows(IllegalArgumentException.class,()->Scoring.roleAverage(List.of()));
        assertThrows(IllegalArgumentException.class,()->Scoring.roleAverage(scores("25","25","25","25","25","25")));
        assertThrows(IllegalArgumentException.class,()->Scoring.Grade.valueOf("UNRATED"));
    }

    @Test
    void scaledTeamAverageDoesNotRoundBeforeCalculatingTheRank() {
        var result=Scoring.summarize(scores("5399.6","5400"),Scoring.ROLE_SCORE_SCALE);
        assertEquals(new BigDecimal("90.00"),result.average());
        assertEquals("A",result.rank());
    }

    private List<BigDecimal> scores(String... values) {
        return Arrays.stream(values).map(BigDecimal::new).toList();
    }
}
