//*
//* EMP-TAX-PARALLEL.jcl
//* Parallel Testing: Run COBOL and Java against the same input,
//* then compare outputs to verify functional equivalence.
//*
//* This job demonstrates the parallel testing safety net described
//* in the modernization strategy. Both the COBOL and Java programs
//* process the same VSAM input and state tax reference data, each
//* producing their own output dataset. A final ISRSUPC (SUPERC) step
//* compares the two outputs byte-for-byte.
//*
//* During modernization, this job runs as part of the regular batch
//* cycle. The COBOL output remains the system of record. The Java
//* output is compared against it. Any mismatch indicates a
//* translation defect that must be resolved before the Java
//* program can replace the COBOL.
//*
//* Steps:
//*   COBOL   - Run the COBOL employee tax processor
//*   JAVA    - Run the Java translation against the same input
//*   COMPARE - Byte-for-byte comparison of COBOL vs Java output
//*
//* Pre-requisites:
//*   - EMPVSAM  : KSDS VSAM cluster, defined and loaded
//*   - STATETAX : State tax rate reference dataset
//*   - STEPLIB  : COBOL load library (EMP-TAX-PROC, FED-TAX-CALC)
//*   - JAVALIB  : Java application JAR and classpath
//*   - IBM Java (or Semeru) available in PATH
//*
//* Return codes:
//*   COBOL step:   0 = normal, 8 = I/O error
//*   JAVA step:    0 = normal, non-0 = exception
//*   COMPARE step: 0 = outputs match, 4 = mismatch detected
//*
//EMPTXPAR JOB (ACCT),'PARALLEL TEST',
//             CLASS=A,
//             MSGCLASS=X,
//             MSGLEVEL=(1,1),
//             NOTIFY=&SYSUID
//*
//*-------------------------------------------------------------------
//* STEP 1: Run the COBOL program (system of record)
//*-------------------------------------------------------------------
//COBOL    EXEC PGM=EMP-TAX-PROC,REGION=4M
//STEPLIB  DD  DSN=YOUR.LOAD.LIBRARY,DISP=SHR
//EMPVSAM  DD  DSN=YOUR.EMPLOYEE.VSAM.CLUSTER,DISP=SHR
//STATETAX DD  DSN=YOUR.STATE.TAX.RATES,DISP=SHR
//EMPTAXO  DD  DSN=YOUR.COBOL.TAX.OUTPUT,
//             DISP=(NEW,CATLG,DELETE),
//             UNIT=SYSDA,
//             SPACE=(CYL,(5,2)),
//             DCB=(RECFM=FB,LRECL=201,BLKSIZE=0)
//SYSOUT   DD  DSN=YOUR.COBOL.TAX.REPORT,
//             DISP=(NEW,CATLG,DELETE),
//             UNIT=SYSDA,
//             SPACE=(CYL,(1,1)),
//             DCB=(RECFM=FB,LRECL=148,BLKSIZE=0)
//*
//*-------------------------------------------------------------------
//* STEP 2: Run the Java translation against the same input
//*
//* The Java program reads the same employee records and state tax
//* rates, producing its own output and report datasets.
//*
//* Paths are supplied to EmployeeTaxProcessor.main via STDENV rather
//* than DD names, so the program can resolve them with plain
//* System.getenv() on any platform. USS paths shown below assume the
//* z/OS datasets have been copied to USS (e.g. via IBM BPXBATCH or
//* IDCAMS + `cp`). For full JZOS ZFile integration — opening the
//* actual VSAM cluster by DD name — see the code-level example in
//* ZosPlatformFactory.java.
//*
//* APP_PLATFORM=zos selects the EBCDIC binary I/O factory.
//*-------------------------------------------------------------------
//JAVA     EXEC PGM=JVMLDM86,REGION=256M,
//         PARM='com.cobolconversion.programs.EmployeeTaxProcessor'
//STEPLIB  DD  DSN=YOUR.JAVA.LOAD.LIBRARY,DISP=SHR
//STDENV   DD  *
  JAVA_HOME=/usr/lpp/java/J8.0_64
  CLASSPATH=/path/to/emp-tax-proc-1.0-SNAPSHOT.jar
  APP_PLATFORM=zos
  INPUT_PATH=/u/yourid/emptax/EMPVSAM.dat
  OUTPUT_PATH=/u/yourid/emptax/EMPTAXO_JAVA.dat
  REPORT_PATH=/u/yourid/emptax/taxreport_java.txt
  RATES_PATH=/u/yourid/emptax/STATE_TAX_RATES.dat
/*
//*
//*-------------------------------------------------------------------
//* STEP 3: Compare COBOL and Java output datasets
//*
//* SUPERC (ISRSUPC) performs a byte-for-byte comparison. RC=0 means
//* the outputs are identical; RC=1 means differences were found.
//* Review the OUTDD listing for details on any mismatches.
//*
//* The Java step writes to a USS path (see STDENV above); SUPERC
//* reads it via PATH= while the COBOL output still comes from the
//* dataset produced by step 1.
//*-------------------------------------------------------------------
//COMPARE  EXEC PGM=ISRSUPC,PARM='DELTAL,LINECMP'
//NEWDD    DD  PATH='/u/yourid/emptax/EMPTAXO_JAVA.dat',
//             PATHOPTS=(ORDONLY)
//OLDDD    DD  DSN=YOUR.COBOL.TAX.OUTPUT,DISP=SHR
//OUTDD    DD  SYSOUT=*
//SYSIN    DD  DUMMY
//*
