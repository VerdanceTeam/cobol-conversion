      *****************************************************************
      * EMPTAXPR.cbl
      * Main Program: Employee Federal and State Tax Withholding
      *               Processor
      *
      * Reads all employee records from a KSDS VSAM file sequentially
      * (START browse), computes federal tax withholding for each by
      * calling FEDTAXCA, looks up the employee's state tax rate from
      * a reference file and computes state withholding, then writes
      * the updated records to an output sequential file and produces
      * a formatted control report.
      *
      * Input  VSAM DD:  EMPVSAM    (employee records)
      * Input   PS  DD:  STATETAX   (state tax rate reference)
      * Output  PS  DD:  EMPTAXO    (updated employee records)
      * Report      DD:  SYSOUT     (control report)
      *****************************************************************
       IDENTIFICATION DIVISION.
       PROGRAM-ID.    EMPTAXPR.
       AUTHOR.        GENERATED.
       DATE-WRITTEN.  2026-03-22.

      *****************************************************************
       ENVIRONMENT DIVISION.
      *****************************************************************

       CONFIGURATION SECTION.
       SOURCE-COMPUTER.  IBM-ZOS.
       OBJECT-COMPUTER.  IBM-ZOS.

       INPUT-OUTPUT SECTION.
       FILE-CONTROL.

           SELECT EMPLOYEE-VSAM-FILE
               ASSIGN       TO "testdata/EMPVSAM.dat"
               ORGANIZATION IS LINE SEQUENTIAL
               FILE STATUS  IS WS-VSAM-STATUS.

           SELECT EMPLOYEE-OUTPUT-FILE
               ASSIGN       TO "testdata/EMPTAXO.dat"
               ORGANIZATION IS LINE SEQUENTIAL
               FILE STATUS  IS WS-OUT-STATUS.

           SELECT REPORT-FILE
               ASSIGN       TO "testdata/taxreport.txt"
               ORGANIZATION IS LINE SEQUENTIAL
               FILE STATUS  IS WS-RPT-STATUS.

           SELECT STATE-TAX-FILE
               ASSIGN       TO "testdata/STATE_TAX_RATES.dat"
               ORGANIZATION IS LINE SEQUENTIAL
               FILE STATUS  IS WS-ST-FILE-STATUS.

      *****************************************************************
       DATA DIVISION.
      *****************************************************************

       FILE SECTION.

      *----------------------------------------------------------------
      * KSDS VSAM Employee Input Record (201 bytes)
      *----------------------------------------------------------------
       FD  EMPLOYEE-VSAM-FILE
           RECORD CONTAINS 201 CHARACTERS.

       COPY EMPREC.

      *----------------------------------------------------------------
      * Sequential Output Record (same layout as input)
      *----------------------------------------------------------------
       FD  EMPLOYEE-OUTPUT-FILE
           RECORD CONTAINS 201 CHARACTERS.

       01  EMPLOYEE-OUTPUT-RECORD   PIC X(201).

      *----------------------------------------------------------------
      * Report / Control Totals File
      *----------------------------------------------------------------
       FD  REPORT-FILE
           RECORD CONTAINS 148 CHARACTERS.

       01  REPORT-RECORD            PIC X(148).

      *----------------------------------------------------------------
      * State Tax Rate Reference File (7 bytes per record)
      *   Positions 1-2: State code    PIC X(2)
      *   Positions 3-7: Tax rate      PIC V9(5)  (e.g. 09300 = 9.3%)
      *----------------------------------------------------------------
       FD  STATE-TAX-FILE
           RECORD CONTAINS 7 CHARACTERS.

       01  STATE-TAX-RECORD.
           05  ST-STATE-CODE         PIC X(2).
           05  ST-STATE-RATE         PIC V9(5).

      *----------------------------------------------------------------
       WORKING-STORAGE SECTION.

       01  WS-FILE-STATUSES.
           05  WS-VSAM-STATUS       PIC XX.
               88  VSAM-SUCCESS             VALUE '00'.
               88  VSAM-END-OF-FILE         VALUE '10'.
               88  VSAM-REC-NOT-FOUND       VALUE '23'.
           05  WS-OUT-STATUS        PIC XX.
               88  OUT-SUCCESS              VALUE '00'.
           05  WS-RPT-STATUS        PIC XX.
               88  RPT-SUCCESS              VALUE '00'.
           05  WS-ST-FILE-STATUS    PIC XX.
               88  ST-FILE-SUCCESS          VALUE '00'.
               88  ST-FILE-EOF              VALUE '10'.

       01  WS-SWITCHES.
           05  WS-EOF-SW            PIC X       VALUE 'N'.
               88  END-OF-VSAM-FILE             VALUE 'Y'.
               88  MORE-VSAM-RECORDS            VALUE 'N'.
           05  WS-ABEND-SW          PIC X       VALUE 'N'.
               88  ABEND-REQUESTED              VALUE 'Y'.
           05  WS-STATE-FOUND-SW    PIC X       VALUE 'N'.
               88  STATE-FOUND                  VALUE 'Y'.
               88  STATE-NOT-FOUND              VALUE 'N'.

       01  WS-COUNTERS.
           05  WS-RECORDS-READ      PIC 9(7)    VALUE 0.
           05  WS-RECORDS-WRITTEN   PIC 9(7)    VALUE 0.
           05  WS-CALC-ERRORS       PIC 9(7)    VALUE 0.
           05  WS-TOTAL-SALARY      PIC 9(13)V99
                                               VALUE 0.
           05  WS-TOTAL-WITHHOLDING PIC 9(13)V99
                                               VALUE 0.
           05  WS-TOTAL-STATE-WITH  PIC 9(13)V99
                                               VALUE 0.

       01  WS-CURRENT-DATE.
           05  WS-CURR-YEAR         PIC 9(4).
           05  WS-CURR-MONTH        PIC 9(2).
           05  WS-CURR-DAY          PIC 9(2).

       01  WS-DATE-DISPLAY          PIC X(8).

      * Linkage parm block passed to FEDTAXCA
       COPY TAXPARMS.

      * State tax rate lookup table — loaded from STATE-TAX-FILE
       01  WS-STATE-TAX-TABLE.
           05  WS-ST-COUNT           PIC 99      VALUE 0.
           05  WS-ST-ENTRY OCCURS 50 TIMES
                           INDEXED BY WS-ST-IDX.
               10  WS-ST-CODE        PIC X(2).
               10  WS-ST-RATE        PIC V9(5).

      * Report line templates
       01  WS-HDR1.
           05  FILLER               PIC X(10)   VALUE '* JOB:'.
           05  FILLER               PIC X(8)    VALUE 'EMPTAXPR'.
           05  FILLER               PIC X(4)    VALUE SPACES.
           05  FILLER               PIC X(8)    VALUE '  DATE:'.
           05  WS-HDR1-DATE         PIC X(10).
           05  FILLER               PIC X(108)  VALUE SPACES.

       01  WS-HDR2.
           05  FILLER               PIC X(40)
               VALUE '* EMPLOYEE FEDERAL AND STATE WITHHOLDING'.
           05  FILLER               PIC X(19)
               VALUE ' CALCULATION REPORT'.
           05  FILLER               PIC X(89) VALUE SPACES.

       01  WS-HDR3.
           05  FILLER               PIC X(10)
               VALUE 'EMP-ID    '.
           05  FILLER               PIC X(26)
               VALUE 'NAME                      '.
           05  FILLER               PIC X(15)
               VALUE '        SALARY '.
           05  FILLER               PIC X(15)
               VALUE '       FED-TAX '.
           05  FILLER               PIC X(15)
               VALUE '     STATE-TAX '.
           05  FILLER               PIC X(10)
               VALUE 'EFF-RATE  '.
           05  FILLER               PIC X(6)    VALUE 'STATUS'.
           05  FILLER               PIC X(51)   VALUE SPACES.

       01  WS-DETAIL-LINE.
           05  WS-DL-EMP-ID         PIC X(9).
           05  FILLER               PIC X       VALUE SPACE.
           05  WS-DL-LAST-NAME      PIC X(25).
           05  FILLER               PIC X       VALUE SPACE.
           05  WS-DL-SALARY         PIC $$$,$$$,$$9.99.
           05  FILLER               PIC X       VALUE SPACE.
           05  WS-DL-FED-TAX        PIC $$$,$$$,$$9.99.
           05  FILLER               PIC X       VALUE SPACE.
           05  WS-DL-STATE-TAX      PIC $$$,$$$,$$9.99.
           05  FILLER               PIC X       VALUE SPACE.
           05  WS-DL-EFF-RATE       PIC Z9.999.
           05  FILLER               PIC X(2)    VALUE '% '.
           05  WS-DL-STATUS         PIC X(2).
           05  FILLER               PIC X(57)   VALUE SPACES.

       01  WS-TOTAL-LINE.
           05  FILLER               PIC X(10)   VALUE '* TOTALS:'.
           05  WS-TL-READ           PIC ZZZ,ZZ9.
           05  FILLER               PIC X(6)    VALUE ' READ '.
           05  WS-TL-WRITTEN        PIC ZZZ,ZZ9.
           05  FILLER               PIC X(9)    VALUE ' WRITTEN '.
           05  WS-TL-ERRORS         PIC ZZZ,ZZ9.
           05  FILLER               PIC X(8)    VALUE ' ERRORS '.
           05  WS-TL-TOT-SALARY     PIC $,$$$,$$$,$$$,$$9.99.
           05  FILLER               PIC X(8)    VALUE ' SALARY '.
           05  WS-TL-TOT-FED        PIC $,$$$,$$$,$$$,$$9.99.
           05  FILLER               PIC X(9)    VALUE ' FED-WHLD'.
           05  WS-TL-TOT-STATE      PIC $,$$$,$$$,$$$,$$9.99.
           05  FILLER               PIC X(8)    VALUE ' ST-WHLD'.
           05  FILLER               PIC X(9)    VALUE SPACES.

       01  WS-ERROR-LINE.
           05  FILLER               PIC X(9)    VALUE '** ERROR:'.
           05  WS-EL-EMP-ID         PIC X(9).
           05  FILLER               PIC X       VALUE SPACE.
           05  WS-EL-MESSAGE        PIC X(80).
           05  FILLER               PIC X(49)   VALUE SPACES.

      *****************************************************************
       PROCEDURE DIVISION.
      *****************************************************************

       0000-MAIN.
           PERFORM 1000-INITIALIZE
           IF NOT ABEND-REQUESTED
               PERFORM 2000-PROCESS-VSAM
                   UNTIL END-OF-VSAM-FILE
                      OR ABEND-REQUESTED
               PERFORM 3000-FINALIZE
           END-IF
           STOP RUN.

      *----------------------------------------------------------------
       1000-INITIALIZE.
           MOVE FUNCTION CURRENT-DATE (1:8) TO WS-DATE-DISPLAY

           MOVE WS-DATE-DISPLAY (1:4) TO WS-CURR-YEAR
           MOVE WS-DATE-DISPLAY (5:2) TO WS-CURR-MONTH
           MOVE WS-DATE-DISPLAY (7:2) TO WS-CURR-DAY

           OPEN INPUT  EMPLOYEE-VSAM-FILE
           IF NOT VSAM-SUCCESS
               PERFORM 9100-VSAM-OPEN-ERROR
               SET ABEND-REQUESTED TO TRUE
               EXIT PARAGRAPH
           END-IF

           OPEN OUTPUT EMPLOYEE-OUTPUT-FILE
           IF NOT OUT-SUCCESS
               PERFORM 9200-OUT-OPEN-ERROR
               SET ABEND-REQUESTED TO TRUE
               EXIT PARAGRAPH
           END-IF

           OPEN OUTPUT REPORT-FILE
           IF NOT RPT-SUCCESS
               PERFORM 9300-RPT-OPEN-ERROR
               SET ABEND-REQUESTED TO TRUE
               EXIT PARAGRAPH
           END-IF

           PERFORM 1050-LOAD-STATE-RATES
           IF ABEND-REQUESTED
               EXIT PARAGRAPH
           END-IF

           PERFORM 1100-WRITE-REPORT-HEADERS.

      *----------------------------------------------------------------
       1050-LOAD-STATE-RATES.
           OPEN INPUT STATE-TAX-FILE
           IF NOT ST-FILE-SUCCESS
               PERFORM 9150-STATE-OPEN-ERROR
               SET ABEND-REQUESTED TO TRUE
               EXIT PARAGRAPH
           END-IF
           MOVE 0 TO WS-ST-COUNT
           PERFORM 1051-READ-STATE-RATE
               UNTIL WS-ST-FILE-STATUS NOT = '00'
                  OR WS-ST-COUNT >= 50
           CLOSE STATE-TAX-FILE.

      *----------------------------------------------------------------
       1051-READ-STATE-RATE.
           READ STATE-TAX-FILE
               AT END
                   CONTINUE
               NOT AT END
                   ADD 1 TO WS-ST-COUNT
                   MOVE ST-STATE-CODE
                       TO WS-ST-CODE (WS-ST-COUNT)
                   MOVE ST-STATE-RATE
                       TO WS-ST-RATE (WS-ST-COUNT)
           END-READ.

      *----------------------------------------------------------------
       1100-WRITE-REPORT-HEADERS.
           MOVE WS-DATE-DISPLAY     TO WS-HDR1-DATE
           MOVE WS-HDR1             TO REPORT-RECORD
           WRITE REPORT-RECORD

           MOVE WS-HDR2             TO REPORT-RECORD
           WRITE REPORT-RECORD

           MOVE WS-HDR3             TO REPORT-RECORD
           WRITE REPORT-RECORD

           MOVE ALL '-'             TO REPORT-RECORD
           WRITE REPORT-RECORD.

      *----------------------------------------------------------------
       2000-PROCESS-VSAM.
           READ EMPLOYEE-VSAM-FILE
               AT END
                   SET END-OF-VSAM-FILE TO TRUE
               NOT AT END
                   PERFORM 2100-CALL-TAX-CALC
                   PERFORM 2110-LOOKUP-STATE-TAX
                   PERFORM 2200-WRITE-OUTPUT
                   PERFORM 2300-WRITE-DETAIL-LINE
           END-READ.

      *----------------------------------------------------------------
       2100-CALL-TAX-CALC.
           ADD 1                    TO WS-RECORDS-READ

           MOVE ER-ANNUAL-SALARY    TO TP-ANNUAL-SALARY
           MOVE ER-FILING-STATUS    TO TP-FILING-STATUS
           MOVE 0                   TO TP-WITHHOLDING
           MOVE 0                   TO TP-EFFECTIVE-RATE
           MOVE 0                   TO TP-RETURN-CODE

           CALL 'FEDTAXCA'      USING TAX-PARMS

           MOVE TP-WITHHOLDING      TO ER-FED-WITHHOLDING
           MOVE TP-EFFECTIVE-RATE   TO ER-EFFECTIVE-RATE
           MOVE TP-RETURN-CODE      TO ER-CALC-RETURN-CODE
           MOVE WS-DATE-DISPLAY     TO ER-LAST-UPDATED

           IF TP-RETURN-CODE NOT = 0
               ADD 1                TO WS-CALC-ERRORS
               PERFORM 9400-CALC-ERROR
           ELSE
               ADD ER-ANNUAL-SALARY TO WS-TOTAL-SALARY
               ADD ER-FED-WITHHOLDING
                                    TO WS-TOTAL-WITHHOLDING
           END-IF.

      *----------------------------------------------------------------
       2110-LOOKUP-STATE-TAX.
           MOVE 0 TO ER-STATE-WITHHOLDING

           IF ER-STATE-CODE = SPACES
               EXIT PARAGRAPH
           END-IF

           SET STATE-NOT-FOUND TO TRUE
           PERFORM VARYING WS-ST-IDX FROM 1 BY 1
                   UNTIL WS-ST-IDX > WS-ST-COUNT
                      OR STATE-FOUND
               IF ER-STATE-CODE = WS-ST-CODE (WS-ST-IDX)
                   SET STATE-FOUND TO TRUE
                   MULTIPLY ER-ANNUAL-SALARY
                       BY WS-ST-RATE (WS-ST-IDX)
                       GIVING ER-STATE-WITHHOLDING
                              ROUNDED
                   ADD ER-STATE-WITHHOLDING
                       TO WS-TOTAL-STATE-WITH
               END-IF
           END-PERFORM

           IF STATE-NOT-FOUND
               PERFORM 9500-UNKNOWN-STATE
               MOVE 0 TO ER-STATE-WITHHOLDING
           END-IF.

      *----------------------------------------------------------------
       2200-WRITE-OUTPUT.
           MOVE EMPLOYEE-RECORD      TO EMPLOYEE-OUTPUT-RECORD
           WRITE EMPLOYEE-OUTPUT-RECORD
           IF NOT OUT-SUCCESS
               PERFORM 9210-OUT-WRITE-ERROR
               SET ABEND-REQUESTED TO TRUE
           ELSE
               ADD 1                TO WS-RECORDS-WRITTEN
           END-IF.

      *----------------------------------------------------------------
       2300-WRITE-DETAIL-LINE.
           MOVE ER-EMPLOYEE-ID      TO WS-DL-EMP-ID
           MOVE ER-LAST-NAME        TO WS-DL-LAST-NAME
           MOVE ER-ANNUAL-SALARY    TO WS-DL-SALARY
           MOVE ER-FED-WITHHOLDING  TO WS-DL-FED-TAX
           MOVE ER-STATE-WITHHOLDING
                                    TO WS-DL-STATE-TAX

           MULTIPLY ER-EFFECTIVE-RATE BY 100
               GIVING WS-DL-EFF-RATE ROUNDED

           IF ER-CALC-RETURN-CODE = 0
               MOVE 'OK'            TO WS-DL-STATUS
           ELSE
               MOVE 'ER'            TO WS-DL-STATUS
           END-IF

           MOVE WS-DETAIL-LINE      TO REPORT-RECORD
           WRITE REPORT-RECORD.

      *----------------------------------------------------------------
       3000-FINALIZE.
           MOVE ALL '-'             TO REPORT-RECORD
           WRITE REPORT-RECORD

           MOVE WS-RECORDS-READ     TO WS-TL-READ
           MOVE WS-RECORDS-WRITTEN  TO WS-TL-WRITTEN
           MOVE WS-CALC-ERRORS      TO WS-TL-ERRORS
           MOVE WS-TOTAL-SALARY     TO WS-TL-TOT-SALARY
           MOVE WS-TOTAL-WITHHOLDING TO WS-TL-TOT-FED
           MOVE WS-TOTAL-STATE-WITH TO WS-TL-TOT-STATE
           MOVE WS-TOTAL-LINE       TO REPORT-RECORD
           WRITE REPORT-RECORD

           CLOSE EMPLOYEE-VSAM-FILE
           CLOSE EMPLOYEE-OUTPUT-FILE
           CLOSE REPORT-FILE.

      *================================================================
      * Error Handling Paragraphs
      *================================================================

       9100-VSAM-OPEN-ERROR.
           MOVE ER-EMPLOYEE-ID      TO WS-EL-EMP-ID
           MOVE SPACES              TO WS-EL-MESSAGE
           STRING 'VSAM OPEN FAILED. FILE STATUS='
                  WS-VSAM-STATUS
                  DELIMITED SIZE    INTO WS-EL-MESSAGE
           MOVE WS-ERROR-LINE       TO REPORT-RECORD
           DISPLAY WS-ERROR-LINE.

       9150-STATE-OPEN-ERROR.
           MOVE SPACES              TO WS-EL-EMP-ID
           MOVE SPACES              TO WS-EL-MESSAGE
           STRING 'STATE TAX FILE OPEN FAILED. FILE STATUS='
                  WS-ST-FILE-STATUS
                  DELIMITED SIZE    INTO WS-EL-MESSAGE
           MOVE WS-ERROR-LINE       TO REPORT-RECORD
           DISPLAY WS-ERROR-LINE.

       9200-OUT-OPEN-ERROR.
           MOVE SPACES              TO WS-EL-EMP-ID
           MOVE SPACES              TO WS-EL-MESSAGE
           STRING 'OUTPUT FILE OPEN FAILED. FILE STATUS='
                  WS-OUT-STATUS
                  DELIMITED SIZE    INTO WS-EL-MESSAGE
           MOVE WS-ERROR-LINE       TO REPORT-RECORD
           DISPLAY WS-ERROR-LINE.

       9210-OUT-WRITE-ERROR.
           MOVE ER-EMPLOYEE-ID      TO WS-EL-EMP-ID
           MOVE SPACES              TO WS-EL-MESSAGE
           STRING 'OUTPUT WRITE FAILED. FILE STATUS='
                  WS-OUT-STATUS
                  DELIMITED SIZE    INTO WS-EL-MESSAGE
           MOVE WS-ERROR-LINE       TO REPORT-RECORD
           DISPLAY WS-ERROR-LINE.

       9300-RPT-OPEN-ERROR.
           MOVE SPACES              TO WS-EL-EMP-ID
           MOVE SPACES              TO WS-EL-MESSAGE
           STRING 'REPORT FILE OPEN FAILED. FILE STATUS='
                  WS-RPT-STATUS
                  DELIMITED SIZE    INTO WS-EL-MESSAGE
           DISPLAY WS-ERROR-LINE.

       9400-CALC-ERROR.
           MOVE ER-EMPLOYEE-ID      TO WS-EL-EMP-ID
           MOVE SPACES              TO WS-EL-MESSAGE
           STRING 'FEDTAXCA RETURNED CODE='
                  ER-CALC-RETURN-CODE
                  ' SALARY='
                  ER-ANNUAL-SALARY
                  ' STATUS='
                  ER-FILING-STATUS
                  DELIMITED SIZE    INTO WS-EL-MESSAGE
           MOVE WS-ERROR-LINE       TO REPORT-RECORD
           WRITE REPORT-RECORD
           DISPLAY WS-ERROR-LINE.

       9500-UNKNOWN-STATE.
           MOVE ER-EMPLOYEE-ID      TO WS-EL-EMP-ID
           MOVE SPACES              TO WS-EL-MESSAGE
           STRING '** WARN: UNKNOWN STATE CODE='
                  ER-STATE-CODE
                  DELIMITED SIZE    INTO WS-EL-MESSAGE
           MOVE WS-ERROR-LINE       TO REPORT-RECORD
           WRITE REPORT-RECORD.
