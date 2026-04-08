//*
//* EMP-TAX-PARALLEL.jcl
//* Parallel Testing: Run COBOL and Java against the same input,
//* then compare outputs to verify functional equivalence.
//*
//* This job demonstrates the parallel testing safety net described
//* in the modernization strategy. Both the COBOL and Java programs
//* process the same VSAM input and state tax reference data, each
//* producing their own output dataset. A final IDCAMS REPRO step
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
//* The Java program reads the same VSAM input and state tax rates,
//* producing its own output and report datasets.
//*
//* APP_PLATFORM=zos tells the Java program to use the z/OS platform
//* factory (EBCDIC binary I/O via JZOS).
//*
//* If running the Java on z/OS USS (not via JZOS), set
//* APP_PLATFORM=unix and point at USS copies of the input files.
//*-------------------------------------------------------------------
//JAVA     EXEC PGM=JVMLDM86,REGION=256M,
//         PARM='com.cobolconversion.programs.EmployeeTaxProcessor'
//STEPLIB  DD  DSN=YOUR.JAVA.LOAD.LIBRARY,DISP=SHR
//STDENV   DD  *
  JAVA_HOME=/usr/lpp/java/J8.0_64
  CLASSPATH=/path/to/emp-tax-proc-1.0-SNAPSHOT.jar
  APP_PLATFORM=zos
/*
//EMPVSAM  DD  DSN=YOUR.EMPLOYEE.VSAM.CLUSTER,DISP=SHR
//STATETAX DD  DSN=YOUR.STATE.TAX.RATES,DISP=SHR
//EMPTAXO  DD  DSN=YOUR.JAVA.TAX.OUTPUT,
//             DISP=(NEW,CATLG,DELETE),
//             UNIT=SYSDA,
//             SPACE=(CYL,(5,2)),
//             DCB=(RECFM=FB,LRECL=201,BLKSIZE=0)
//SYSOUT   DD  DSN=YOUR.JAVA.TAX.REPORT,
//             DISP=(NEW,CATLG,DELETE),
//             UNIT=SYSDA,
//             SPACE=(CYL,(1,1)),
//             DCB=(RECFM=FB,LRECL=148,BLKSIZE=0)
//*
//*-------------------------------------------------------------------
//* STEP 3: Compare COBOL and Java output datasets
//*
//* SUPERC (ISRSUPC) performs a byte-for-byte comparison. RC=0 means
//* the outputs are identical; RC=1 means differences were found.
//* Review the OUTDD listing for details on any mismatches.
//*-------------------------------------------------------------------
//COMPARE  EXEC PGM=ISRSUPC,PARM='DELTAL,LINECMP'
//NEWDD    DD  DSN=YOUR.JAVA.TAX.OUTPUT,DISP=SHR
//OLDDD    DD  DSN=YOUR.COBOL.TAX.OUTPUT,DISP=SHR
//OUTDD    DD  SYSOUT=*
//SYSIN    DD  DUMMY
//*
