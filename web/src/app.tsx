import type { UserManager } from 'oidc-client-ts'
import { useCallback, useState } from 'react'
import { createBrowserRouter } from 'react-router'
import { AppLayout } from '@/components/layout/app-layout'
import { AppointmentPage } from '@/pages/appointments/appointment'
import { AppointmentsPage } from '@/pages/appointments/appointments'
import { BookAppointmentPage } from '@/pages/appointments/book'
import { OfferPage } from '@/pages/appointments/offer'
import { BillingPage } from '@/pages/billing/billing'
import { GiveCreditsPage } from '@/pages/billing/give-credits'
import { ShopPage } from '@/pages/billing/shop'
import { BookingsPage } from '@/pages/booking/bookings'
import { ClassPage } from '@/pages/booking/class'
import { PlanningPage } from '@/pages/booking/planning'
import { SetupPage } from '@/pages/booking/setup'
import { TimetablePage } from '@/pages/booking/timetable'
import { OfflineApp } from '@/offline/offline-app'
import { CalendarPage } from '@/pages/calendar'
import { ConsentsPage } from '@/pages/consents'
import { CrashPage } from '@/pages/crash'
import { AddEntryPage } from '@/pages/diary/add-entry'
import { DiaryPage } from '@/pages/diary/diary'
import { HomePage } from '@/pages/home'
import { IntegrationsPage } from '@/pages/integrations/integrations'
import { ItemsPage } from '@/pages/items'
import { JoinPage } from '@/pages/join'
import { MembersPage } from '@/pages/members'
import { NotFoundPage } from '@/pages/not-found'
import { NotificationsPage } from '@/pages/notifications'
import { ConversationPage } from '@/pages/messages/conversation'
import { MessagesPage } from '@/pages/messages/messages'
import { NewConversationPage } from '@/pages/messages/new'
import { ReportsPage } from '@/pages/messages/reports'
import { NewRecipePage } from '@/pages/recipes/new-recipe'
import { RecipePage } from '@/pages/recipes/recipe'
import { RecipesPage } from '@/pages/recipes/recipes'
import { SignInPage } from '@/pages/sign-in'
import { TargetsPage } from '@/pages/targets'
import { BenchmarkPage, BenchmarksPage } from '@/pages/training/benchmarks'
import { ExercisesPage } from '@/pages/training/exercises'
import { FiguresPage } from '@/pages/training/figures'
import { LogWorkoutPage, WorkoutPage } from '@/pages/training/log'
import { ProgramPage, ProgramsPage } from '@/pages/training/programs'
import { ProgressPage, RecordsPage } from '@/pages/training/records'
import { TimerPage } from '@/pages/training/timer'
import { TrainingOverviewPage } from '@/pages/training/training'
import { WodsPage } from '@/pages/training/wods'
import { TrendsPage } from '@/pages/trends/trends'
import { YourDataPage } from '@/pages/your-data'
import { SignedInApp } from '@/signed-in-app'
import { ConsentGate } from '@/tenancy/consent-gate'
import { TenantGate } from '@/tenancy/tenant-gate'

const createRouter = () =>
  createBrowserRouter([
    {
      element: (
        <ConsentGate>
          <AppLayout />
        </ConsentGate>
      ),
      errorElement: <CrashPage />,
      children: [
        {
          element: <TenantGate />,
          children: [
            { index: true, element: <HomePage /> },
            { path: 'diary', element: <DiaryPage /> },
            { path: 'diary/:date', element: <DiaryPage /> },
            { path: 'diary/:date/add', element: <AddEntryPage /> },
            { path: 'timetable', element: <TimetablePage /> },
            { path: 'timetable/:date', element: <TimetablePage /> },
            { path: 'bookings', element: <BookingsPage /> },
            { path: 'appointments', element: <AppointmentsPage /> },
            { path: 'appointments/new', element: <BookAppointmentPage /> },
            { path: 'appointments/offer', element: <OfferPage /> },
            { path: 'appointments/:id', element: <AppointmentPage /> },
            { path: 'messages', element: <MessagesPage /> },
            { path: 'messages/new', element: <NewConversationPage /> },
            { path: 'messages/reports', element: <ReportsPage /> },
            { path: 'messages/:id', element: <ConversationPage /> },
            { path: 'shop', element: <ShopPage /> },
            { path: 'credits', element: <GiveCreditsPage /> },
            { path: 'billing', element: <BillingPage /> },
            { path: 'integrations', element: <IntegrationsPage /> },
            { path: 'classes/:id', element: <ClassPage /> },
            { path: 'planning', element: <PlanningPage /> },
            { path: 'planning/setup', element: <SetupPage /> },
            { path: 'notifications', element: <NotificationsPage /> },
            { path: 'recipes', element: <RecipesPage /> },
            { path: 'recipes/new', element: <NewRecipePage /> },
            { path: 'recipes/:id', element: <RecipePage /> },
            { path: 'targets', element: <TargetsPage /> },
            { path: 'trends', element: <TrendsPage /> },
            { path: 'calendar', element: <CalendarPage /> },
            { path: 'calendar/:date', element: <CalendarPage /> },
            { path: 'training', element: <TrainingOverviewPage /> },
            { path: 'training/log', element: <LogWorkoutPage /> },
            { path: 'training/workouts/:id', element: <WorkoutPage /> },
            { path: 'training/wods', element: <WodsPage /> },
            { path: 'training/wods/:date', element: <WodsPage /> },
            { path: 'training/benchmarks', element: <BenchmarksPage /> },
            { path: 'training/benchmarks/:code', element: <BenchmarkPage /> },
            { path: 'training/records', element: <RecordsPage /> },
            { path: 'training/records/:id', element: <ProgressPage /> },
            { path: 'training/exercises', element: <ExercisesPage /> },
            { path: 'training/timer', element: <TimerPage /> },
            { path: 'training/programs', element: <ProgramsPage /> },
            { path: 'training/programs/new', element: <ProgramPage key="new" /> },
            { path: 'training/programs/:id', element: <ProgramPage /> },
            { path: 'figures', element: <FiguresPage /> },
            { path: 'items', element: <ItemsPage /> },
            { path: 'members', element: <MembersPage /> },
          ],
        },
        { path: 'join', element: <JoinPage /> },
        { path: 'consents', element: <ConsentsPage /> },
        { path: 'your-data', element: <YourDataPage /> },
        { path: '*', element: <NotFoundPage /> },
      ],
    },
  ])

/** For everybody but operators. */
export function App({ userManager }: { userManager: UserManager }) {
  const [router] = useState(createRouter)
  const goOn = useCallback(
    (path: string) => void router.navigate(path, { replace: true }),
    [router],
  )
  return (
    <SignedInApp
      userManager={userManager}
      router={router}
      home="/"
      signIn={<SignInPage />}
      offline={<OfflineApp onLeave={goOn} />}
    />
  )
}
