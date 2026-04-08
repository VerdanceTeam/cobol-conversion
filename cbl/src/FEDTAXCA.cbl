      *****************************************************************
      * FEDTAXCA.cbl
      * Subprogram: Federal Income Tax Withholding Calculator
      *
      * Computes annual federal income tax withholding for a single
      * employee based on 2025 IRS tax brackets (single filer).
      *
      * CALL 'FEDTAXCA' USING TAX-PARMS
      *****************************************************************
       IDENTIFICATION DIVISION.
       PROGRAM-ID.    FEDTAXCA.
       AUTHOR.        GENERATED.
       DATE-WRITTEN.  2026-03-22.

      *****************************************************************
       DATA DIVISION.
      *****************************************************************

       WORKING-STORAGE SECTION.

      * 2025 Federal Tax Brackets - Single Filer
      * Bracket floors, ceilings, base tax, and marginal rate
       01  WS-BRACKET-TABLE.
           05  WS-BRACKET OCCURS 7 TIMES
                         INDEXED BY WS-BRK-IDX.
               10  WS-BRK-FLOOR     PIC 9(9)V99 COMP-3.
               10  WS-BRK-CEILING   PIC 9(9)V99 COMP-3.
               10  WS-BRK-BASE-TAX  PIC 9(9)V99 COMP-3.
               10  WS-BRK-RATE      PIC V999    COMP-3.

       01  WS-TAXABLE-INCOME        PIC 9(9)V99 COMP-3.
       01  WS-BRACKET-INCOME        PIC 9(9)V99 COMP-3.
       01  WS-MARGINAL-TAX          PIC 9(9)V99 COMP-3.
       01  WS-MATCHED-IDX           PIC 9(2)    COMP.
       01  WS-BRACKET-FOUND         PIC X       VALUE 'N'.
           88  BRACKET-FOUND                    VALUE 'Y'.
           88  BRACKET-NOT-FOUND                VALUE 'N'.

      *****************************************************************
       LINKAGE SECTION.

       COPY TAXPARMS.

      *****************************************************************
       PROCEDURE DIVISION USING TAX-PARMS.
      *****************************************************************

       0000-MAIN.
           PERFORM 1000-INITIALIZE
           PERFORM 2000-VALIDATE-INPUT
           IF TP-SUCCESS
               PERFORM 3000-LOAD-BRACKETS
               PERFORM 4000-FIND-BRACKET
               PERFORM 5000-COMPUTE-TAX
               PERFORM 6000-COMPUTE-EFFECTIVE-RATE
           END-IF
           GOBACK.

      *----------------------------------------------------------------
       1000-INITIALIZE.
           MOVE 0                   TO TP-WITHHOLDING
           MOVE 0                   TO TP-EFFECTIVE-RATE
           MOVE 0                   TO TP-RETURN-CODE
           MOVE 0                   TO WS-TAXABLE-INCOME
           MOVE 0                   TO WS-BRACKET-INCOME
           MOVE 0                   TO WS-MARGINAL-TAX
           MOVE 0                   TO WS-MATCHED-IDX
           SET BRACKET-NOT-FOUND    TO TRUE.

      *----------------------------------------------------------------
       2000-VALIDATE-INPUT.
           IF TP-ANNUAL-SALARY < 0
               MOVE 1               TO TP-RETURN-CODE
               EXIT PARAGRAPH
           END-IF
           IF TP-FILING-STATUS NOT = 'S'
          AND TP-FILING-STATUS NOT = 'M'
          AND TP-FILING-STATUS NOT = 'P'
          AND TP-FILING-STATUS NOT = 'H'
               MOVE 2               TO TP-RETURN-CODE
           END-IF.

      *----------------------------------------------------------------
      * Load 2025 IRS Tax Brackets for Single Filer.
      * NOTE: Only single-filer brackets are implemented in this
      *       version; other statuses default to single-filer rates.
      *       Floor, Ceiling, Base-Tax-At-Floor, Marginal-Rate
      *----------------------------------------------------------------
       3000-LOAD-BRACKETS.
           MOVE        0.00         TO WS-BRK-FLOOR   (1)
           MOVE    11925.00         TO WS-BRK-CEILING  (1)
           MOVE        0.00         TO WS-BRK-BASE-TAX (1)
           MOVE        .100         TO WS-BRK-RATE     (1)

           MOVE    11925.00         TO WS-BRK-FLOOR   (2)
           MOVE    48475.00         TO WS-BRK-CEILING  (2)
           MOVE     1192.50         TO WS-BRK-BASE-TAX (2)
           MOVE        .120         TO WS-BRK-RATE     (2)

           MOVE    48475.00         TO WS-BRK-FLOOR   (3)
           MOVE   103350.00         TO WS-BRK-CEILING  (3)
           MOVE     5578.50         TO WS-BRK-BASE-TAX (3)
           MOVE        .220         TO WS-BRK-RATE     (3)

           MOVE   103350.00         TO WS-BRK-FLOOR   (4)
           MOVE   197300.00         TO WS-BRK-CEILING  (4)
           MOVE    17651.50         TO WS-BRK-BASE-TAX (4)
           MOVE        .240         TO WS-BRK-RATE     (4)

           MOVE   197300.00         TO WS-BRK-FLOOR   (5)
           MOVE   250525.00         TO WS-BRK-CEILING  (5)
           MOVE    40199.50         TO WS-BRK-BASE-TAX (5)
           MOVE        .320         TO WS-BRK-RATE     (5)

           MOVE   250525.00         TO WS-BRK-FLOOR   (6)
           MOVE   626350.00         TO WS-BRK-CEILING  (6)
           MOVE    57231.00         TO WS-BRK-BASE-TAX (6)
           MOVE        .350         TO WS-BRK-RATE     (6)

           MOVE   626350.00         TO WS-BRK-FLOOR   (7)
           MOVE  9999999.99         TO WS-BRK-CEILING  (7)
           MOVE   188769.75         TO WS-BRK-BASE-TAX (7)
           MOVE        .370         TO WS-BRK-RATE     (7).

      *----------------------------------------------------------------
       4000-FIND-BRACKET.
           MOVE TP-ANNUAL-SALARY    TO WS-TAXABLE-INCOME
           PERFORM VARYING WS-BRK-IDX FROM 1 BY 1
                   UNTIL WS-BRK-IDX > 7 OR BRACKET-FOUND
               IF  WS-TAXABLE-INCOME >= WS-BRK-FLOOR  (WS-BRK-IDX)
               AND WS-TAXABLE-INCOME <  WS-BRK-CEILING (WS-BRK-IDX)
                   SET BRACKET-FOUND TO TRUE
                   MOVE WS-BRK-IDX  TO WS-MATCHED-IDX
               END-IF
           END-PERFORM.

      *----------------------------------------------------------------
       5000-COMPUTE-TAX.
           IF BRACKET-NOT-FOUND
               MOVE 7               TO WS-MATCHED-IDX
           END-IF

           SUBTRACT WS-BRK-FLOOR (WS-MATCHED-IDX)
               FROM WS-TAXABLE-INCOME
               GIVING WS-BRACKET-INCOME

           MULTIPLY WS-BRACKET-INCOME
               BY WS-BRK-RATE     (WS-MATCHED-IDX)
               GIVING WS-MARGINAL-TAX
                      ROUNDED

           ADD WS-BRK-BASE-TAX  (WS-MATCHED-IDX)
               WS-MARGINAL-TAX
               GIVING TP-WITHHOLDING
                      ROUNDED.

      *----------------------------------------------------------------
       6000-COMPUTE-EFFECTIVE-RATE.
           IF TP-ANNUAL-SALARY > 0
               DIVIDE TP-WITHHOLDING
                   BY TP-ANNUAL-SALARY
                   GIVING TP-EFFECTIVE-RATE
                          ROUNDED
           END-IF.
